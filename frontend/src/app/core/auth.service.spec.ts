import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthService } from './auth.service';
import { environment } from '../../environments/environment';

const STORAGE_KEY = 'olivesmart_session_v1';

function toBase64Url(input: string): string {
  const bytes = new TextEncoder().encode(input);
  let binary = '';
  for (const byte of bytes) {
    binary += String.fromCharCode(byte);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function makeJwt(payload: Record<string, unknown>): string {
  const header = toBase64Url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const body = toBase64Url(JSON.stringify(payload));
  return `${header}.${body}.sig`;
}

describe('AuthService', () => {
  let httpMock: HttpTestingController;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    sessionStorage.clear();
  });

  it('decodes Base64URL payloads with missing padding (= and ==) and UTF-8 characters', () => {
    const service = TestBed.inject(AuthService);

    // Ensure we exercise remainder === 2 and remainder === 3 and UTF-8 accents
    const payloads = [
      { preferred_username: 'el-mahdi-é', note: '' },
      { preferred_username: 'el-mahdi-é', note: 'a' },
      { preferred_username: 'el-mahdi-é', note: 'aa' },
    ];
    const remainders = new Set<number>();

    for (const payload of payloads) {
      const token = makeJwt(payload);
      const b64Part = token.split('.')[1];
      remainders.add(b64Part.length % 4);
      const decoded = service.decodeJwtPayload(token);
      expect(decoded['preferred_username']).toBe(payload.preferred_username);
    }

    expect(remainders.has(2)).toBe(true);
    expect(remainders.has(3)).toBe(true);
  });

  it('returns an empty object for malformed tokens or invalid Base64URL length', () => {
    const service = TestBed.inject(AuthService);
    expect(service.decodeJwtPayload('not-a-jwt')).toEqual({});
    expect(service.decodeJwtPayload('hdr.a.sig')).toEqual({});
    expect(service.decodeJwtPayload('hdr.!!!.sig')).toEqual({});
  });

  it('purges expired sessions from sessionStorage during initialization', () => {
    sessionStorage.setItem(
      STORAGE_KEY,
      JSON.stringify({
        accessToken: 'expired-token',
        username: 'farmer1',
        roles: ['FARMER'],
        parcelIds: [],
        expiresAt: Date.now() - 60_000,
      })
    );

    const service = TestBed.inject(AuthService);
    expect(service.isAuthenticated()).toBe(false);
    expect(service.session()).toBeNull();
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();
  });

  it('restores a valid non-expired session from sessionStorage', () => {
    sessionStorage.setItem(
      STORAGE_KEY,
      JSON.stringify({
        accessToken: 'valid-token',
        username: 'agro1',
        roles: ['AGRONOMIST'],
        parcelIds: ['p-1'],
        expiresAt: Date.now() + 120_000,
      })
    );

    const service = TestBed.inject(AuthService);
    expect(service.isAuthenticated()).toBe(true);
    expect(service.username()).toBe('agro1');
    expect(service.canValidateHarvest()).toBe(true);
    expect(service.canRequestForecast()).toBe(true);
    expect(service.canGenerateScenarios()).toBe(true);
    expect(service.canCreateParcel()).toBe(true);
    expect(service.canTrainModel()).toBe(false);
  });

  it('ignores stored sessions missing accessToken or invalid JSON', () => {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify({ username: 'ghost' }));
    expect(TestBed.inject(AuthService).session()).toBeNull();

    TestBed.resetTestingModule();
    sessionStorage.setItem(STORAGE_KEY, '{invalid-json');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    httpMock = TestBed.inject(HttpTestingController);
    expect(TestBed.inject(AuthService).session()).toBeNull();
  });

  it('logs in via Keycloak token endpoint, normalizes roles, and updates RBAC signals', async () => {
    const service = TestBed.inject(AuthService);
    const futureExp = Math.floor(Date.now() / 1000) + 3600;
    const token = makeJwt({
      preferred_username: 'dr.amîne',
      realm_access: { roles: ['data_scientist', 'unknown_role'] },
      roles: ['DATA_SCIENTIST'],
      parcel_ids: [101, 'p-2'],
      exp: futureExp,
    });

    const loginPromise = service.login('  dr.amine  ', 'secret123');
    const expectedUrl = `${environment.keycloakUrl}/realms/${environment.keycloakRealm}/protocol/openid-connect/token`;
    const req = httpMock.expectOne(expectedUrl);
    expect(req.request.method).toBe('POST');
    expect(req.request.headers.get('Content-Type')).toBe('application/x-www-form-urlencoded');
    expect(req.request.body).toContain('grant_type=password');
    expect(req.request.body).toContain('username=dr.amine');
    req.flush({ access_token: token, expires_in: 3600 });

    const session = await loginPromise;
    expect(session.username).toBe('dr.amîne');
    expect(session.roles).toEqual(['DATA_SCIENTIST']);
    expect(session.parcelIds).toEqual(['101', 'p-2']);
    expect(session.expiresAt).toBe(futureExp * 1000);

    expect(service.isAuthenticated()).toBe(true);
    expect(service.canTrainModel()).toBe(true);
    expect(service.canRequestForecast()).toBe(true);
    expect(service.canValidateHarvest()).toBe(false);
    expect(service.canGenerateScenarios()).toBe(false);
    expect(service.canCreateParcel()).toBe(false);
    expect(sessionStorage.getItem(STORAGE_KEY)).toContain('dr.amîne');

    service.logout();
    expect(service.isAuthenticated()).toBe(false);
    expect(service.username()).toBe('');
    expect(service.roles()).toEqual([]);
    expect(sessionStorage.getItem(STORAGE_KEY)).toBeNull();
  });

  it('falls back to trimmed username when JWT lacks preferred_username', async () => {
    const service = TestBed.inject(AuthService);
    const token = makeJwt({ realm_access: { roles: ['FARMER'] } });

    const loginPromise = service.login('  farmer1  ', 'pass');
    const req = httpMock.expectOne(
      `${environment.keycloakUrl}/realms/${environment.keycloakRealm}/protocol/openid-connect/token`
    );
    req.flush({ access_token: token });

    const session = await loginPromise;
    expect(session.username).toBe('farmer1');
    expect(session.roles).toEqual(['FARMER']);
    expect(session.expiresAt).toBeUndefined();
    expect(service.canCreateParcel()).toBe(true);
    expect(service.canRequestForecast()).toBe(false);
  });
});
