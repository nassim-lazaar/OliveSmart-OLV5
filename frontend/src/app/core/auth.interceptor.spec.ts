import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';
import { environment } from '../../environments/environment';
import { AuthSession } from './models';

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  const sessionSig = signal<AuthSession | null>(null);

  beforeEach(() => {
    sessionSig.set({
      accessToken: 'jwt-token-123',
      username: 'agronomist1',
      roles: ['AGRONOMIST'],
      parcelIds: [],
    });

    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: { session: sessionSig.asReadonly() },
        },
      ],
    });

    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('attaches Bearer token for API Gateway requests', () => {
    http.get(`${environment.apiGatewayUrl}/api/parcels`).subscribe();
    const req = httpMock.expectOne(`${environment.apiGatewayUrl}/api/parcels`);
    expect(req.request.headers.get('Authorization')).toBe('Bearer jwt-token-123');
    req.flush([]);
  });

  it('attaches Bearer token for relative /api/ requests', () => {
    http.get('/api/harvests').subscribe();
    const req = httpMock.expectOne('/api/harvests');
    expect(req.request.headers.get('Authorization')).toBe('Bearer jwt-token-123');
    req.flush([]);
  });

  it('skips Authorization header for Keycloak token URL', () => {
    const tokenUrl = `${environment.keycloakUrl}/realms/${environment.keycloakRealm}/protocol/openid-connect/token`;
    http.post(tokenUrl, 'grant_type=password').subscribe();
    const req = httpMock.expectOne(tokenUrl);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('does not overwrite an existing Authorization header', () => {
    http
      .get(`${environment.apiGatewayUrl}/api/farms`, {
        headers: { Authorization: 'Bearer custom-token' },
      })
      .subscribe();
    const req = httpMock.expectOne(`${environment.apiGatewayUrl}/api/farms`);
    expect(req.request.headers.get('Authorization')).toBe('Bearer custom-token');
    req.flush([]);
  });

  it('omits Authorization header when there is no active session', () => {
    sessionSig.set(null);
    http.get(`${environment.apiGatewayUrl}/api/farms`).subscribe();
    const req = httpMock.expectOne(`${environment.apiGatewayUrl}/api/farms`);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush([]);
  });
});
