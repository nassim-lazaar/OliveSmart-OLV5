import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient, HttpHeaders, HttpParams } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { AuthSession, UserRole } from './models';

const ALLOWED_ROLES: readonly UserRole[] = ['FARMER', 'AGRONOMIST', 'DATA_SCIENTIST', 'ADMIN'];
const STORAGE_KEY = 'olivesmart_session_v1';

interface KeycloakTokenResponse {
  access_token: string;
  expires_in?: number;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly _session = signal<AuthSession | null>(this.restoreSession());

  readonly session = this._session.asReadonly();
  readonly isAuthenticated = computed(() => this._session() !== null);
  readonly username = computed(() => this._session()?.username ?? '');
  readonly roles = computed<UserRole[]>(() => this._session()?.roles ?? []);

  readonly canValidateHarvest = computed(() => this.hasAnyRole('AGRONOMIST', 'ADMIN'));
  readonly canRequestForecast = computed(() =>
    this.hasAnyRole('AGRONOMIST', 'DATA_SCIENTIST', 'ADMIN')
  );
  readonly canGenerateScenarios = computed(() => this.hasAnyRole('AGRONOMIST', 'ADMIN'));
  readonly canTrainModel = computed(() => this.hasAnyRole('DATA_SCIENTIST', 'ADMIN'));
  readonly canCreateParcel = computed(() => this.hasAnyRole('FARMER', 'AGRONOMIST', 'ADMIN'));

  hasAnyRole(...expected: UserRole[]): boolean {
    const current = this.roles();
    return expected.some((r) => current.includes(r));
  }

  /**
   * Decodes a JWT payload safely with Base64URL normalization AND proper `=` padding,
   * plus UTF-8 decoding so accented names/usernames render accurately.
   */
  decodeJwtPayload(token: string): Record<string, unknown> {
    const parts = token.split('.');
    if (parts.length < 2) {
      return {};
    }
    try {
      let base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
      const remainder = base64.length % 4;
      if (remainder === 2) {
        base64 += '==';
      } else if (remainder === 3) {
        base64 += '=';
      } else if (remainder === 1) {
        throw new Error('Invalid Base64URL length');
      }

      const binary = atob(base64);
      const bytes = Uint8Array.from(binary, (c) => c.charCodeAt(0));
      const decoded = new TextDecoder('utf-8').decode(bytes);
      return JSON.parse(decoded) as Record<string, unknown>;
    } catch {
      return {};
    }
  }

  async login(username: string, password: string): Promise<AuthSession> {
    const url = `${environment.keycloakUrl}/realms/${environment.keycloakRealm}/protocol/openid-connect/token`;
    const body = new HttpParams()
      .set('grant_type', 'password')
      .set('client_id', environment.keycloakClientId)
      .set('username', username.trim())
      .set('password', password);

    const headers = new HttpHeaders({ 'Content-Type': 'application/x-www-form-urlencoded' });
    const resp = await firstValueFrom(
      this.http.post<KeycloakTokenResponse>(url, body.toString(), { headers })
    );

    const payload = this.decodeJwtPayload(resp.access_token);
    const realmAccess = payload['realm_access'] as { roles?: unknown } | undefined;
    const realmRoles = Array.isArray(realmAccess?.roles) ? (realmAccess.roles as string[]) : [];
    const directRoles = Array.isArray(payload['roles']) ? (payload['roles'] as string[]) : [];

    const normalizedRoles = Array.from(
      new Set([...realmRoles, ...directRoles].map((r) => r.toUpperCase()))
    ).filter((r): r is UserRole => (ALLOWED_ROLES as readonly string[]).includes(r));

    const parcelIds = Array.isArray(payload['parcel_ids'])
      ? (payload['parcel_ids'] as unknown[]).map(String)
      : [];

    const expSec = typeof payload['exp'] === 'number' ? payload['exp'] : undefined;
    const session: AuthSession = {
      accessToken: resp.access_token,
      username: typeof payload['preferred_username'] === 'string'
        ? payload['preferred_username']
        : username.trim(),
      roles: normalizedRoles,
      parcelIds,
      expiresAt: expSec ? expSec * 1000 : undefined,
    };

    this._session.set(session);
    try {
      sessionStorage.setItem(STORAGE_KEY, JSON.stringify(session));
    } catch {
      // Ignore storage quota / private mode issues
    }
    return session;
  }

  logout(): void {
    this._session.set(null);
    try {
      sessionStorage.removeItem(STORAGE_KEY);
    } catch {
      // Ignore
    }
  }

  private restoreSession(): AuthSession | null {
    try {
      const raw = sessionStorage.getItem(STORAGE_KEY);
      if (!raw) return null;
      const parsed = JSON.parse(raw) as AuthSession;
      if (!parsed?.accessToken) return null;
      if (parsed.expiresAt && parsed.expiresAt < Date.now() + 10_000) {
        sessionStorage.removeItem(STORAGE_KEY);
        return null;
      }
      return parsed;
    } catch {
      return null;
    }
  }
}
