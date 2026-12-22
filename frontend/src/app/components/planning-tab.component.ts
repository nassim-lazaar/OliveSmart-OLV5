import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DecimalPipe } from '@angular/common';
import { CampaignPlan, Forecast, Parcel } from '../core/models';
import { OliveApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';

@Component({
  selector: 'app-planning-tab',
  standalone: true,
  imports: [FormsModule, DecimalPipe],
  template: `
    <div class="stack-lg">
      <!-- Top Control Card -->
      <section class="panel">
        <div class="panel-header" style="margin-bottom:0;">
          <div>
            <h2 class="panel-title">Planification de campagne & scénarios</h2>
            <p class="panel-subtitle">
              Génération <code class="mono">PRUDENT / MEDIAN / OPTIMISTIC</code>, main-d'œuvre, logistique et suivi des écarts (&gt;&nbsp;15&nbsp;%).
            </p>
          </div>
          <div class="controls">
            <label class="camp-label" for="plan-camp">Campagne</label>
            <input
              id="plan-camp"
              type="number"
              class="input mono camp-input"
              [ngModel]="campaign()"
              (ngModelChange)="onCampaignInput(+$event)"
            />
            @if (auth.canGenerateScenarios()) {
              <button
                type="button"
                class="btn btn-primary"
                [disabled]="busy() || parcels().length === 0"
                (click)="generateScenarios()"
              >
                @if (busy()) {
                  <span class="spinner"></span>
                }
                Générer les 3 scénarios
              </button>
            }
          </div>
        </div>

        @if (feedback(); as fb) {
          <div
            class="banner"
            [class.banner-ok]="fb.kind === 'ok'"
            [class.banner-error]="fb.kind === 'err'"
            style="margin-top: 14px;"
          >
            {{ fb.text }}
          </div>
        }
      </section>

      @if (campaignPlan(); as plan) {
        <!-- Scenario Cards -->
        <div class="scenario-grid">
          @for (sc of plan.scenarios; track sc.id) {
            <article
              class="scenario-card"
              [class.scenario-median]="sc.type === 'MEDIAN'"
              [class.scenario-prudent]="sc.type === 'PRUDENT'"
              [class.scenario-optimistic]="sc.type === 'OPTIMISTIC'"
            >
              <div class="sc-top">
                <span class="sc-type mono">{{ sc.type }}</span>
                <span class="sc-count">{{ sc.plans.length }} parcelles</span>
              </div>
              <div class="sc-tonnage mono">
                {{ sc.totalKg / 1000 | number: '1.1-1' }} <small>tonnes</small>
              </div>
              <div class="sc-meta">
                <div>
                  <span class="sc-meta-label">Main-d'œuvre estimée</span>
                  <strong class="mono">{{ sc.laborNeeds }} ouvriers</strong>
                </div>
                <div>
                  <span class="sc-meta-label">Logistique</span>
                  <span>{{ sc.logistics }}</span>
                </div>
              </div>
            </article>
          }
        </div>

        <!-- Regional Bias Chips -->
        @if (regionalBiasEntries().length > 0) {
          <section class="panel">
            <h3 class="section-title">Biais prévision vs réalisé par région (scénario médian)</h3>
            <div class="bias-chips">
              @for (entry of regionalBiasEntries(); track entry.region) {
                <div class="bias-chip" [class.bias-alert]="abs(entry.bias) > 15">
                  <span class="bias-region">{{ entry.region }}</span>
                  <strong class="mono">
                    {{ entry.bias > 0 ? '+' : '' }}{{ entry.bias | number: '1.1-1' }}%
                  </strong>
                </div>
              }
            </div>
          </section>
        }

        <!-- Campaign Plan Table -->
        <section class="panel">
          <h3 class="section-title">Suivi par parcelle — scénario médian (campagne {{ campaign() }})</h3>
          <div class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th>Parcelle</th>
                  <th>Région</th>
                  <th>Surface (ha)</th>
                  <th>Date prévue</th>
                  <th>Attendu (kg)</th>
                  <th>Réalisé (kg)</th>
                  <th>Écart (%)</th>
                </tr>
              </thead>
              <tbody>
                @for (item of medianPlans(); track item.id) {
                  <tr>
                    <td style="font-weight: 600;">{{ parcelName(item.parcelId) }}</td>
                    <td>{{ item.region }}</td>
                    <td class="mono">{{ item.areaHa | number: '1.1-1' }}</td>
                    <td class="mono">{{ item.plannedDate }}</td>
                    <td class="mono">{{ item.expectedKg | number: '1.0-0' }}</td>
                    <td class="mono">
                      @if (item.actualKg !== null) {
                        {{ item.actualKg | number: '1.0-0' }}
                      } @else {
                        <span class="muted">En attente</span>
                      }
                    </td>
                    <td class="mono">
                      @if (item.gapPct !== null) {
                        <span
                          class="pill"
                          [class.pill-danger]="abs(item.gapPct) > 15"
                          [class.pill-ok]="abs(item.gapPct) <= 15"
                        >
                          {{ item.gapPct > 0 ? '+' : '' }}{{ item.gapPct | number: '1.1-1' }}%
                        </span>
                      } @else {
                        <span class="muted">—</span>
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>
      } @else {
        <div class="empty-state panel">
          Aucun scénario généré pour la campagne <strong class="mono">{{ campaign() }}</strong>.
          @if (auth.canGenerateScenarios()) {
            Utilisez le bouton « Générer les 3 scénarios » ci-dessus.
          }
        </div>
      }
    </div>
  `,
  styles: [`
    .controls {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 10px;
    }

    .camp-label {
      font-size: 12px;
      font-weight: 600;
      color: var(--ink-secondary);
    }

    .camp-input {
      width: 96px;
    }

    .scenario-grid {
      display: grid;
      grid-template-columns: repeat(3, minmax(0, 1fr));
      gap: 16px;
    }

    .scenario-card {
      background: var(--surface);
      border: 1px solid var(--border);
      border-top: 3px solid var(--border-strong);
      border-radius: var(--radius-lg);
      padding: 20px 22px;
      display: flex;
      flex-direction: column;
      gap: 12px;
      box-shadow: var(--shadow-sm);
    }

    .scenario-prudent {
      border-top-color: var(--amber);
    }

    .scenario-optimistic {
      border-top-color: var(--olive-600);
    }

    .scenario-median {
      background: var(--olive-800);
      border-color: var(--olive-900);
      border-top: 3px solid var(--amber);
      color: #F6F5F0;
      box-shadow: var(--shadow-md);
    }

    .sc-top {
      display: flex;
      justify-content: space-between;
      align-items: center;
    }

    .sc-type {
      font-size: 12px;
      font-weight: 700;
      letter-spacing: 0.04em;
      color: var(--olive-700);
    }

    .scenario-median .sc-type {
      color: #B7D4C0;
    }

    .sc-count {
      font-size: 11.5px;
      color: var(--ink-muted);
    }

    .scenario-median .sc-count {
      color: #B7D4C0;
    }

    .sc-tonnage {
      font-size: 30px;
      font-weight: 700;
      letter-spacing: -0.025em;
      color: var(--olive-900);
      line-height: 1.15;
    }

    .sc-tonnage small {
      font-size: 14px;
      font-weight: 500;
      color: var(--ink-muted);
    }

    .scenario-median .sc-tonnage,
    .scenario-median .sc-tonnage small {
      color: #FFFFFF;
    }

    .sc-meta {
      display: flex;
      flex-direction: column;
      gap: 8px;
      padding-top: 10px;
      border-top: 1px solid var(--border);
      font-size: 12.5px;
    }

    .scenario-median .sc-meta {
      border-top-color: rgba(216, 228, 220, 0.22);
    }

    .sc-meta > div {
      display: flex;
      flex-direction: column;
      gap: 2px;
    }

    .sc-meta-label {
      font-size: 11px;
      color: var(--ink-muted);
    }

    .scenario-median .sc-meta-label {
      color: #B7D4C0;
    }

    .bias-chips {
      display: flex;
      flex-wrap: wrap;
      gap: 10px;
    }

    .bias-chip {
      padding: 10px 14px;
      border-radius: var(--radius-sm);
      border: 1px solid var(--sage);
      background: var(--sage-soft);
      display: flex;
      flex-direction: column;
      gap: 2px;
    }

    .bias-region {
      font-size: 11.5px;
      color: var(--ink-secondary);
    }

    .bias-chip strong {
      font-size: 16px;
      color: var(--olive-800);
    }

    .bias-alert {
      background: var(--terracotta-bg);
      border-color: var(--terracotta-border);
    }

    .bias-alert strong {
      color: var(--terracotta-deep);
    }

    .muted {
      color: var(--ink-muted);
    }

    @media (max-width: 900px) {
      .scenario-grid {
        grid-template-columns: 1fr;
      }
    }
  `],
})
export class PlanningTabComponent {
  readonly auth = inject(AuthService);
  private readonly api = inject(OliveApiService);

  readonly parcels = input.required<Parcel[]>();
  readonly forecasts = input.required<Forecast[]>();
  readonly campaignPlan = input<CampaignPlan | null>(null);
  readonly campaign = input.required<number>();

  readonly campaignChanged = output<number>();
  readonly planRefreshRequested = output<number>();

  readonly busy = signal(false);
  readonly feedback = signal<{ kind: 'ok' | 'err'; text: string } | null>(null);

  readonly regionalBiasEntries = computed(() => {
    const map = this.campaignPlan()?.regionalBiasPct ?? {};
    return Object.entries(map).map(([region, bias]) => ({ region, bias }));
  });

  readonly medianPlans = computed(() => {
    const scenarios = this.campaignPlan()?.scenarios ?? [];
    return scenarios.find((s) => s.type === 'MEDIAN')?.plans ?? [];
  });

  abs(val: number): number {
    return Math.abs(val);
  }

  parcelName(id: string): string {
    return this.parcels().find((p) => p.id === id)?.name ?? id.slice(0, 8);
  }

  onCampaignInput(val: number): void {
    if (Number.isFinite(val) && val >= 2000 && val <= 2100) {
      this.campaignChanged.emit(Math.trunc(val));
    }
  }

  async generateScenarios(): Promise<void> {
    this.busy.set(true);
    this.feedback.set(null);
    try {
      const camp = this.campaign();
      const parcelInputs = this.parcels().map((p) => {
        const fc = this.forecasts().find(
          (f) =>
            f.parcelId === p.id &&
            f.campaign === camp &&
            f.status === 'COMPLETED' &&
            f.estimateKgHa !== null
        );
        const est = fc?.estimateKgHa ?? (p.irrigationMode === 'DRIP' ? 4100 : 2500);
        return {
          parcelId: p.id,
          region: p.region,
          areaHa: p.areaHa,
          estimateKgHa: est,
          lowerKgHa: fc?.lowerKgHa ?? Math.round(est * 0.84),
          upperKgHa: fc?.upperKgHa ?? Math.round(est * 1.16),
          plannedDate: `${camp}-11-15`,
        };
      });

      await this.api.generateScenarios({ campaign: camp, parcels: parcelInputs });
      this.feedback.set({
        kind: 'ok',
        text: `Scénarios PRUDENT / MEDIAN / OPTIMISTIC générés pour la campagne ${camp}.`,
      });
      this.planRefreshRequested.emit(camp);
    } catch (err) {
      this.feedback.set({ kind: 'err', text: this.api.extractErrorMessage(err) });
    } finally {
      this.busy.set(false);
    }
  }
}
