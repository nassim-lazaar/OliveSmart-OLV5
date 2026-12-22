import { Component, computed, effect, inject, signal } from '@angular/core';
import { AuthService } from './core/auth.service';
import { OliveApiService } from './core/api.service';
import {
  CampaignPlan,
  ExperimentsReport,
  Farm,
  Forecast,
  Harvest,
  NotificationItem,
  Parcel,
  TabKey,
} from './core/models';
import { LoginViewComponent } from './components/login-view.component';
import { ParcelMapTabComponent } from './components/parcel-map-tab.component';
import { HarvestsTabComponent } from './components/harvests-tab.component';
import { ForecastsTabComponent } from './components/forecasts-tab.component';
import { PlanningTabComponent } from './components/planning-tab.component';
import { MlLabTabComponent } from './components/ml-lab-tab.component';
import { NotificationsTabComponent } from './components/notifications-tab.component';

interface TabDef {
  key: TabKey;
  label: string;
}

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [
    LoginViewComponent,
    ParcelMapTabComponent,
    HarvestsTabComponent,
    ForecastsTabComponent,
    PlanningTabComponent,
    MlLabTabComponent,
    NotificationsTabComponent,
  ],
  template: `
    @if (!auth.isAuthenticated()) {
      <app-login-view (authenticated)="onAuthenticated()" />
    } @else {
      <div class="app-shell">
        <!-- Top Brand Header -->
        <header class="topbar">
          <div class="topbar-inner">
            <div class="topbar-brand">
              <div class="logo-box" aria-hidden="true">
                <svg viewBox="0 0 64 64" width="24" height="24" fill="none">
                  <path
                    d="M48 15C34 14 20 24 17 39c-.6 3-.6 5.9 0 8.9 3 .6 5.9.6 8.9 0C41 45 50 31 49 17a2 2 0 0 0-1-2Z"
                    fill="#E1EAE3"
                  />
                  <path
                    d="M17.5 47.5C26 37 36 27 46.5 18.5"
                    stroke="#2D4A36"
                    stroke-width="3"
                    stroke-linecap="round"
                  />
                </svg>
              </div>
              <div>
                <div class="brand-title">OliveSmart <span class="brand-tag mono">OLV-5</span></div>
                <div class="brand-sub">Atlas Agronomic Workbench · PostGIS · RabbitMQ · SHAP</div>
              </div>
            </div>

            <div class="topbar-right">
              @if (selectedParcel(); as sp) {
                <div class="active-parcel-pill" title="Parcelle synchronisée entre les onglets">
                  <span class="dot-olive" aria-hidden="true"></span>
                  <span>{{ sp.name }}</span>
                </div>
              }

              <button
                type="button"
                class="hdr-btn"
                [disabled]="loading()"
                (click)="refreshAll()"
                title="Synchroniser les données"
              >
                @if (loading()) {
                  <span class="spinner" aria-hidden="true"></span>
                }
                Actualiser
              </button>

              <div class="user-box">
                <strong>{{ auth.username() }}</strong>
                <span class="role-badge mono">{{ rolesLabel() }}</span>
              </div>

              <button type="button" class="hdr-btn hdr-logout" (click)="logout()">
                Quitter
              </button>
            </div>
          </div>
        </header>

        <!-- Primary Navigation Tabs -->
        <nav class="tabbar" aria-label="Modules OliveSmart">
          <div class="tabbar-inner" role="tablist">
            @for (t of tabs; track t.key) {
              <button
                type="button"
                role="tab"
                class="tab-btn"
                [attr.aria-selected]="activeTab() === t.key"
                [class.tab-active]="activeTab() === t.key"
                (click)="activeTab.set(t.key)"
              >
                <span>{{ t.label }}</span>
                @if (t.key === 'notifications' && unreadCount() > 0) {
                  <span class="notif-badge mono" aria-label="Alertes non lues">{{ unreadCount() }}</span>
                }
              </button>
            }
          </div>
        </nav>

        <!-- Active Workspace View -->
        <main class="workspace">
          @if (loadWarning()) {
            <div class="banner banner-warn mt-0 mb-12" role="status">
              <strong>Chargement partiel :</strong>
              <span>{{ loadWarning() }}</span>
            </div>
          }

          @switch (activeTab()) {
            @case ('map') {
              <app-parcel-map-tab
                [farms]="farms()"
                [parcels]="parcels()"
                [selectedParcel]="selectedParcel()"
                (selectParcel)="selectedParcel.set($event)"
                (refreshRequested)="refreshAll()"
              />
            }
            @case ('harvests') {
              <app-harvests-tab
                [parcels]="parcels()"
                [selectedParcel]="selectedParcel()"
                [harvests]="harvests()"
                (selectParcel)="selectedParcel.set($event)"
                (refreshRequested)="refreshAll()"
              />
            }
            @case ('forecasts') {
              <app-forecasts-tab
                [parcels]="parcels()"
                [selectedParcel]="selectedParcel()"
                [forecasts]="forecasts()"
                (selectParcel)="selectedParcel.set($event)"
                (refreshRequested)="refreshAll()"
              />
            }
            @case ('planning') {
              <app-planning-tab
                [parcels]="parcels()"
                [forecasts]="forecasts()"
                [campaignPlan]="campaignPlan()"
                [campaign]="planCampaign()"
                (campaignChanged)="onCampaignChange($event)"
                (planRefreshRequested)="loadPlan($event)"
              />
            }
            @case ('ml') {
              <app-ml-lab-tab
                [report]="mlReport()"
                (refreshRequested)="refreshAll()"
              />
            }
            @case ('notifications') {
              <app-notifications-tab
                [notifications]="notifications()"
                (markedRead)="onNotificationMarkedRead($event)"
              />
            }
          }
        </main>
      </div>
    }
  `,
  styles: [`
    .app-shell {
      min-height: 100vh;
      display: flex;
      flex-direction: column;
    }

    .topbar {
      background: var(--olive-800);
      color: #F6F5F0;
      border-bottom: 1px solid var(--olive-900);
    }

    .topbar-inner {
      max-width: 1360px;
      margin: 0 auto;
      padding: 11px 24px;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 14px;
    }

    .topbar-brand {
      display: flex;
      align-items: center;
      gap: 12px;
    }

    .logo-box {
      width: 38px;
      height: 38px;
      border-radius: 10px;
      background: rgba(246, 245, 240, 0.12);
      border: 1px solid rgba(246, 245, 240, 0.24);
      display: flex;
      align-items: center;
      justify-content: center;
    }

    .brand-title {
      font-size: 16px;
      font-weight: 800;
      letter-spacing: -0.02em;
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .brand-tag {
      font-size: 10.5px;
      font-weight: 600;
      background: rgba(246, 245, 240, 0.16);
      color: #EEF4EF;
      padding: 1px 6px;
      border-radius: 4px;
    }

    .brand-sub {
      font-size: 11.5px;
      color: #C2D4C6;
    }

    .topbar-right {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 10px;
    }

    .active-parcel-pill {
      display: inline-flex;
      align-items: center;
      gap: 7px;
      padding: 5px 11px;
      border-radius: 999px;
      background: rgba(246, 245, 240, 0.1);
      border: 1px solid rgba(246, 245, 240, 0.22);
      font-size: 12px;
      font-weight: 500;
      color: #F6F5F0;
    }

    .dot-olive {
      width: 7px;
      height: 7px;
      border-radius: 50%;
      background: #9CCBA8;
    }

    .hdr-btn {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      padding: 6px 12px;
      border-radius: var(--radius-sm);
      border: 1px solid rgba(246, 245, 240, 0.26);
      background: rgba(246, 245, 240, 0.08);
      color: #FFFFFF;
      font-size: 12.5px;
      font-weight: 600;
      cursor: pointer;
      transition: background-color 0.14s ease, border-color 0.14s ease;
    }

    .hdr-btn:hover:not(:disabled) {
      background: rgba(246, 245, 240, 0.16);
      border-color: rgba(246, 245, 240, 0.38);
    }

    .hdr-btn:disabled {
      opacity: 0.6;
      cursor: not-allowed;
    }

    .hdr-logout {
      border-color: rgba(240, 204, 176, 0.45);
      color: #FBE9DA;
    }

    .hdr-logout:hover:not(:disabled) {
      background: rgba(200, 109, 59, 0.28);
      border-color: rgba(240, 204, 176, 0.7);
    }

    .user-box {
      display: flex;
      flex-direction: column;
      align-items: flex-end;
      line-height: 1.25;
      padding-left: 8px;
      border-left: 1px solid rgba(246, 245, 240, 0.2);
      gap: 2px;
    }

    .user-box strong {
      font-size: 12.5px;
      font-weight: 600;
    }

    .role-badge {
      font-size: 10px;
      font-weight: 600;
      color: #EBF2EC;
      background: rgba(246, 245, 240, 0.14);
      padding: 1px 6px;
      border-radius: 999px;
      letter-spacing: 0.02em;
    }

    .tabbar {
      background: rgba(255, 255, 255, 0.96);
      border-bottom: 1px solid var(--border);
      position: sticky;
      top: 0;
      z-index: 600;
      backdrop-filter: blur(8px);
    }

    .tabbar-inner {
      max-width: 1360px;
      margin: 0 auto;
      padding: 0 24px;
      display: flex;
      gap: 2px;
      overflow-x: auto;
      scrollbar-width: none;
    }

    .tabbar-inner::-webkit-scrollbar {
      display: none;
    }

    .tab-btn {
      position: relative;
      display: inline-flex;
      align-items: center;
      gap: 7px;
      padding: 12px 15px;
      border: none;
      border-bottom: 2.5px solid transparent;
      background: transparent;
      font-size: 13.5px;
      font-weight: 600;
      color: var(--ink-muted);
      cursor: pointer;
      white-space: nowrap;
      transition: color 0.14s ease, border-color 0.14s ease, background-color 0.14s ease;
    }

    .tab-btn:hover {
      color: var(--olive-800);
      background: var(--bg);
    }

    .tab-active {
      color: var(--olive-800);
      border-bottom-color: var(--olive-800);
      background: transparent;
    }

    .notif-badge {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: 19px;
      height: 19px;
      padding: 0 5px;
      border-radius: 999px;
      background: var(--terracotta);
      color: #FFFFFF;
      font-size: 10.5px;
      font-weight: 700;
    }

    .workspace {
      max-width: 1360px;
      width: 100%;
      margin: 0 auto;
      padding: 24px 24px 52px;
      flex: 1;
    }

    .mt-0 {
      margin-top: 0;
    }

    @media (max-width: 720px) {
      .topbar-inner,
      .tabbar-inner,
      .workspace {
        padding-left: 14px;
        padding-right: 14px;
      }

      .user-box {
        border-left: none;
        padding-left: 0;
      }

      .active-parcel-pill,
      .brand-sub {
        display: none;
      }

      .tab-btn {
        padding: 11px 12px;
        font-size: 13px;
      }
    }
  `],
})
export class AppComponent {
  readonly auth = inject(AuthService);
  private readonly api = inject(OliveApiService);

  readonly tabs: readonly TabDef[] = [
    { key: 'map', label: 'Carte & Parcelles' },
    { key: 'harvests', label: 'Récoltes' },
    { key: 'forecasts', label: 'Prévisions IA' },
    { key: 'planning', label: 'Planification' },
    { key: 'ml', label: 'Labo ML' },
    { key: 'notifications', label: 'Alertes' },
  ];

  readonly activeTab = signal<TabKey>('map');
  readonly loading = signal(false);
  readonly loadWarning = signal<string | null>(null);

  readonly farms = signal<Farm[]>([]);
  readonly parcels = signal<Parcel[]>([]);
  readonly selectedParcel = signal<Parcel | null>(null);
  readonly harvests = signal<Harvest[]>([]);
  readonly forecasts = signal<Forecast[]>([]);
  readonly planCampaign = signal(2026);
  readonly campaignPlan = signal<CampaignPlan | null>(null);
  readonly notifications = signal<NotificationItem[]>([]);
  readonly mlReport = signal<ExperimentsReport | null>(null);

  readonly unreadCount = computed(
    () => this.notifications().filter((n) => n.status === 'UNREAD').length
  );

  readonly rolesLabel = computed(() => this.auth.roles().join(' · ') || 'USER');

  constructor() {
    effect(() => {
      if (this.auth.isAuthenticated()) {
        this.refreshAll();
      }
    });
  }

  onAuthenticated(): void {
    this.activeTab.set('map');
    // Initial data load is triggered reactively by the constructor effect() on auth.isAuthenticated()
  }

  logout(): void {
    this.auth.logout();
    this.farms.set([]);
    this.parcels.set([]);
    this.selectedParcel.set(null);
    this.harvests.set([]);
    this.forecasts.set([]);
    this.campaignPlan.set(null);
    this.notifications.set([]);
    this.mlReport.set(null);
    this.loadWarning.set(null);
  }

  onCampaignChange(camp: number): void {
    this.planCampaign.set(camp);
    this.loadPlan(camp);
  }

  onNotificationMarkedRead(id: string): void {
    this.notifications.update((list) =>
      list.map((item) => (item.id === id ? { ...item, status: 'READ' } : item))
    );
  }

  async loadPlan(camp: number): Promise<void> {
    try {
      const plan = await this.api.getCampaignPlan(camp);
      this.campaignPlan.set(plan);
    } catch {
      this.campaignPlan.set(null);
    }
  }

  async refreshAll(): Promise<void> {
    if (!this.auth.isAuthenticated()) return;
    this.loading.set(true);
    this.loadWarning.set(null);

    const results = await Promise.allSettled([
      this.api.getFarms(),
      this.api.getParcels(),
      this.api.getHarvests(),
      this.api.getForecasts(),
      this.api.getNotifications(),
      this.api.getExperimentsSummary(),
    ]);

    const failed: string[] = [];

    if (results[0].status === 'fulfilled') {
      this.farms.set(results[0].value);
    } else {
      failed.push('exploitations');
    }

    if (results[1].status === 'fulfilled') {
      const list = results[1].value;
      this.parcels.set(list);
      const current = this.selectedParcel();
      if (!current || !list.some((p) => p.id === current.id)) {
        this.selectedParcel.set(list[0] ?? null);
      }
    } else {
      failed.push('parcelles');
    }

    if (results[2].status === 'fulfilled') {
      this.harvests.set(results[2].value);
    } else {
      failed.push('récoltes');
    }

    if (results[3].status === 'fulfilled') {
      this.forecasts.set(results[3].value);
    } else {
      failed.push('prévisions');
    }

    if (results[4].status === 'fulfilled') {
      this.notifications.set(results[4].value);
    } else {
      failed.push('alertes');
    }

    if (results[5].status === 'fulfilled') {
      this.mlReport.set(results[5].value);
    } else {
      failed.push('labo ML');
    }

    await this.loadPlan(this.planCampaign());

    if (failed.length > 0) {
      this.loadWarning.set(`Certains services n'ont pas répondu : ${failed.join(', ')}.`);
    }

    this.loading.set(false);
  }
}
