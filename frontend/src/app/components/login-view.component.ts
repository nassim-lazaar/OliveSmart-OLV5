import { Component, inject, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../core/auth.service';
import { AuthSession, DemoAccount } from '../core/models';
import { OliveApiService } from '../core/api.service';

@Component({
  selector: 'app-login-view',
  standalone: true,
  imports: [FormsModule],
  template: `
    <div class="login-shell">
      <div class="login-split">
        <!-- Editorial agronomic context column -->
        <aside class="login-brand">
          <div class="brand-lockup">
            <div class="brand-mark" aria-hidden="true">
              <svg viewBox="0 0 64 64" width="32" height="32" fill="none">
                <path
                  d="M48 15C34 14 20 24 17 39c-.6 3-.6 5.9 0 8.9 3 .6 5.9.6 8.9 0C41 45 50 31 49 17a2 2 0 0 0-1-2Z"
                  fill="#E1EAE3"
                />
                <path
                  d="M17.5 47.5C26 37 36 27 46.5 18.5"
                  stroke="#2D4A36"
                  stroke-width="2.6"
                  stroke-linecap="round"
                />
                <circle cx="24" cy="24" r="6" fill="#3E6349" stroke="#F6F5F0" stroke-width="2" />
              </svg>
            </div>
            <div>
              <div class="brand-name">OliveSmart</div>
              <div class="brand-code mono">OLV-5 · Maroc</div>
            </div>
          </div>

          <h1 class="hero-headline">
            Prévision du rendement oléicole calibrée par parcelles
          </h1>
          <p class="hero-copy">
            Plateforme de pilotage agronomique combinant cartographie PostGIS, suivi des récoltes,
            inférence asynchrone avec intervalles conformes à 90&nbsp;%, explicabilité SHAP et
            planification de campagne.
          </p>

          <dl class="spec-grid">
            <div>
              <dt>Données spatiales</dt>
              <dd class="mono">PostGIS + Leaflet</dd>
            </div>
            <div>
              <dt>Orchestration</dt>
              <dd class="mono">RabbitMQ · AMQP</dd>
            </div>
            <div>
              <dt>Incertitude</dt>
              <dd class="mono">CQR 90&nbsp;%</dd>
            </div>
            <div>
              <dt>Sécurité</dt>
              <dd class="mono">Keycloak OIDC</dd>
            </div>
          </dl>

          <div class="brand-footer">
            EMSI Marrakech · Architecture microservices distribuée
          </div>
        </aside>

        <!-- Sign-in card -->
        <section class="login-card" aria-label="Authentification Keycloak">
          <div class="card-head">
            <h2>Connexion</h2>
            <p>Realm Keycloak <code class="mono">OliveSmart</code></p>
          </div>

          <form (ngSubmit)="submit()" class="stack-md">
            <div class="field">
              <label for="login-user">Nom d'utilisateur</label>
              <input
                id="login-user"
                name="username"
                class="input"
                type="text"
                autocomplete="username"
                [(ngModel)]="username"
                required
                placeholder="ex. agronomist1"
              />
            </div>

            <div class="field">
              <label for="login-pass">Mot de passe</label>
              <input
                id="login-pass"
                name="password"
                class="input"
                type="password"
                autocomplete="current-password"
                [(ngModel)]="password"
                required
                placeholder="••••••••"
              />
            </div>

            @if (errorMsg()) {
              <div class="banner banner-error" role="alert">
                <span>{{ errorMsg() }}</span>
              </div>
            }

            <button
              type="submit"
              class="btn btn-primary submit-btn"
              [disabled]="loading()"
            >
              @if (loading()) {
                <span class="spinner" aria-hidden="true"></span>
                <span>Authentification OIDC…</span>
              } @else {
                <span>Se connecter</span>
              }
            </button>
          </form>

          <div class="demo-section">
            <div class="demo-heading">Comptes de démonstration (1 clic)</div>
            <div class="demo-grid">
              @for (acc of demoAccounts; track acc.username) {
                <button
                  type="button"
                  class="demo-chip"
                  [class.demo-chip-active]="username === acc.username"
                  [disabled]="loading()"
                  (click)="signInAsDemo(acc)"
                >
                  <span class="demo-role">{{ acc.roleLabel }}</span>
                  <span class="demo-cred mono">{{ acc.username }} / {{ acc.password }}</span>
                  <span class="demo-hint">{{ acc.hint }}</span>
                </button>
              }
            </div>
          </div>
        </section>
      </div>
    </div>
  `,
  styles: [`
    .login-shell {
      min-height: 100vh;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 28px 20px;
      background:
        radial-gradient(circle at 14% 18%, rgba(45, 74, 54, 0.1), transparent 44%),
        radial-gradient(circle at 86% 82%, rgba(200, 109, 59, 0.08), transparent 38%),
        var(--bg);
    }

    .login-split {
      width: 100%;
      max-width: 1000px;
      display: grid;
      grid-template-columns: 1.08fr 0.92fr;
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 18px;
      overflow: hidden;
      box-shadow: 0 22px 54px rgba(30, 51, 36, 0.1);
    }

    .login-brand {
      background: var(--olive-800);
      color: #F6F5F0;
      padding: 42px 38px;
      display: flex;
      flex-direction: column;
      justify-content: space-between;
      gap: 28px;
      position: relative;
    }

    .login-brand::after {
      content: '';
      position: absolute;
      inset: 0;
      background-image:
        linear-gradient(to right, rgba(225, 234, 227, 0.055) 1px, transparent 1px),
        linear-gradient(to bottom, rgba(225, 234, 227, 0.055) 1px, transparent 1px);
      background-size: 34px 34px;
      pointer-events: none;
    }

    .login-brand > * {
      position: relative;
      z-index: 1;
    }

    .brand-lockup {
      display: flex;
      align-items: center;
      gap: 12px;
    }

    .brand-mark {
      width: 44px;
      height: 44px;
      border-radius: 11px;
      background: rgba(246, 245, 240, 0.12);
      border: 1px solid rgba(246, 245, 240, 0.25);
      display: flex;
      align-items: center;
      justify-content: center;
    }

    .brand-name {
      font-size: 19px;
      font-weight: 800;
      letter-spacing: -0.02em;
    }

    .brand-code {
      font-size: 11.5px;
      color: #C2D4C6;
    }

    .hero-headline {
      margin: 0;
      font-size: 28px;
      line-height: 1.18;
      font-weight: 700;
      letter-spacing: -0.022em;
      color: #FFFFFF;
    }

    .hero-copy {
      margin: 12px 0 0;
      font-size: 13.5px;
      line-height: 1.62;
      color: #D2E0D5;
      max-width: 44ch;
    }

    .spec-grid {
      margin: 0;
      display: grid;
      grid-template-columns: repeat(2, 1fr);
      gap: 12px;
      padding-top: 18px;
      border-top: 1px solid rgba(225, 234, 227, 0.2);
    }

    .spec-grid dt {
      font-size: 11px;
      color: #B4C8B9;
    }

    .spec-grid dd {
      margin: 2px 0 0;
      font-size: 12.5px;
      font-weight: 600;
      color: #FFFFFF;
    }

    .brand-footer {
      font-size: 11.5px;
      color: #A9BFAE;
    }

    .login-card {
      padding: 38px 34px;
      display: flex;
      flex-direction: column;
      justify-content: center;
      gap: 20px;
      background: var(--surface);
    }

    .card-head h2 {
      margin: 0;
      font-size: 22px;
      font-weight: 700;
      letter-spacing: -0.015em;
      color: var(--olive-900);
    }

    .card-head p {
      margin: 4px 0 0;
      font-size: 12.5px;
      color: var(--ink-muted);
    }

    .card-head code {
      background: var(--sage-soft);
      color: var(--olive-800);
      padding: 1px 6px;
      border-radius: 4px;
      font-size: 11.5px;
    }

    .submit-btn {
      width: 100%;
      padding: 10px 14px;
      font-size: 14px;
    }

    .demo-section {
      padding-top: 16px;
      border-top: 1px solid var(--border);
    }

    .demo-heading {
      font-size: 12px;
      font-weight: 600;
      color: var(--ink-secondary);
      margin-bottom: 10px;
    }

    .demo-grid {
      display: grid;
      grid-template-columns: repeat(2, 1fr);
      gap: 8px;
    }

    .demo-chip {
      text-align: left;
      padding: 10px 12px;
      border-radius: var(--radius-sm);
      border: 1px solid var(--border);
      background: var(--bg);
      cursor: pointer;
      display: flex;
      flex-direction: column;
      gap: 2px;
      transition: background-color 0.14s ease, border-color 0.14s ease, transform 0.1s ease;
    }

    .demo-chip:hover:not(:disabled) {
      background: var(--sage-soft);
      border-color: var(--olive-600);
    }

    .demo-chip-active {
      background: var(--sage-soft);
      border-color: var(--olive-800);
      box-shadow: inset 3px 0 0 var(--olive-800);
    }

    .demo-role {
      font-size: 12.5px;
      font-weight: 700;
      color: var(--olive-900);
    }

    .demo-cred {
      font-size: 10.5px;
      color: var(--ink-secondary);
    }

    .demo-hint {
      font-size: 10.5px;
      color: var(--ink-muted);
    }

    @media (max-width: 820px) {
      .login-split {
        grid-template-columns: 1fr;
      }

      .login-brand {
        padding: 28px 24px;
        gap: 18px;
      }

      .hero-headline {
        font-size: 22px;
      }

      .login-card {
        padding: 28px 24px;
      }
    }
  `],
})
export class LoginViewComponent {
  private readonly auth = inject(AuthService);
  private readonly api = inject(OliveApiService);

  readonly authenticated = output<AuthSession>();

  username = 'agronomist1';
  password = 'agro123';
  readonly loading = signal(false);
  readonly errorMsg = signal<string | null>(null);

  readonly demoAccounts: readonly DemoAccount[] = [
    { roleLabel: 'Agriculteur', username: 'farmer1', password: 'farmer123', hint: 'Parcelles & récoltes' },
    { roleLabel: 'Agronome', username: 'agronomist1', password: 'agro123', hint: 'Validation & prévisions' },
    { roleLabel: 'Data Scientist', username: 'datascientist1', password: 'ds123', hint: 'Labo ML & SHAP' },
    { roleLabel: 'Administrateur', username: 'admin1', password: 'admin123', hint: 'Accès complet' },
  ];

  async signInAsDemo(acc: DemoAccount): Promise<void> {
    this.username = acc.username;
    this.password = acc.password;
    await this.submit();
  }

  async submit(): Promise<void> {
    if (!this.username.trim() || !this.password) {
      this.errorMsg.set('Veuillez renseigner votre identifiant et votre mot de passe.');
      return;
    }
    this.loading.set(true);
    this.errorMsg.set(null);
    try {
      const session = await this.auth.login(this.username, this.password);
      this.authenticated.emit(session);
    } catch (err) {
      const detail = this.api.extractErrorMessage(err);
      this.errorMsg.set(`Authentification Keycloak impossible : ${detail}`);
    } finally {
      this.loading.set(false);
    }
  }
}
