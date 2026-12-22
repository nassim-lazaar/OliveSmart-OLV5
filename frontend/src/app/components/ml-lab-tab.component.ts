import { Component, computed, inject, input, output, signal } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { BiasMetrics, ExperimentsReport } from '../core/models';
import { OliveApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';

const PREFERRED_MODEL_ORDER = [
  'baseline_mean',
  'ridge',
  'random_forest',
  'xgboost',
  'catboost',
  'resmlp_pytorch',
];

@Component({
  selector: 'app-ml-lab-tab',
  standalone: true,
  imports: [DecimalPipe],
  template: `
    <div class="stack-lg">
      @if (report(); as r) {
        <!-- Header Bar -->
        <section class="panel">
          <div class="panel-header" style="margin-bottom:0;">
            <div>
              <h2 class="panel-title">Labo ML — {{ r.model_version }}</h2>
              <p class="panel-subtitle mono">
                Dataset {{ r.dataset_version }} · {{ r.dataset_rows | number: '1.0-0' }} lignes · CQR ±{{ r.conformal_cqr_margin_kg_ha }} kg/ha ({{ (r.target_confidence * 100) | number: '1.0-0' }}%)
              </p>
            </div>
            <div class="header-controls">
              <span
                class="pill"
                [class.pill-ok]="r.deployment_approved"
                [class.pill-danger]="!r.deployment_approved"
              >
                {{ r.deployment_approved ? 'Déploiement approuvé' : 'Seuil non atteint' }}
              </span>
              @if (auth.canTrainModel()) {
                <button
                  type="button"
                  class="btn btn-primary btn-sm"
                  [disabled]="busy()"
                  (click)="triggerRetrain()"
                >
                  @if (busy()) {
                    <span class="spinner"></span>
                  }
                  Ré-entraîner (POST /api/ml/train)
                </button>
              }
              <button type="button" class="btn btn-ghost btn-sm" (click)="refreshRequested.emit()">
                Actualiser
              </button>
            </div>
          </div>

          @if (isSyntheticDisaggregation()) {
            <div class="banner banner-warn method-note" style="margin-top: 14px;">
              <p class="method-note-text">
                <strong class="method-note-label">Note méthodologique (intégrité des données)&nbsp;:</strong>
                {{
                  r.data_source_note ||
                    'Track B (banc opérationnel parcellaire marocain) : les métriques de ce tableau reflètent une désagrégation semi-synthétique calibrée avec NASA POWER en direct (timeout 3 s + fallback) et proxies agronomiques déterministes S2/WaPOR. Le benchmark scientifique Track A (notebook M1–M8) repose à 100 % sur des données réelles FAOSTAT QCL (45 pays, 1967–2024) + NASA POWER (6 bassins marocains pondérés, 1981–2025) avec ResMLP, Attn-BiGRU, 1D-TCN, CQR 90 % et SHAP.'
                }}
              </p>
            </div>
          }

          @if (trainMsg(); as msg) {
            <div
              class="banner"
              [class.banner-info]="msg.kind === 'ok'"
              [class.banner-error]="msg.kind === 'err'"
              style="margin-top: 12px;"
            >
              {{ msg.text }}
            </div>
          }
        </section>

        <!-- Model Comparison Table (6 models + graceful dynamic keys) -->
        <section class="panel">
          <div class="panel-header" style="margin-bottom: 12px;">
            <div>
              <h3 class="section-title" style="margin:0;">Comparaison des modèles (split chronologique)</h3>
              <p class="panel-subtitle">
                Familles suivies : <code class="mono">baseline_mean, ridge, random_forest, xgboost, catboost, resmlp_pytorch</code> (et toute clé supplémentaire).
              </p>
            </div>
            <span class="pill pill-olive mono">Champion : {{ r.best_model }}</span>
          </div>

          <div class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th>Modèle</th>
                  <th>MAE (kg/ha)</th>
                  <th>RMSE (kg/ha)</th>
                  <th>Err. rel. robuste</th>
                  <th>R²</th>
                  <th>Couverture 90%</th>
                  <th>Train (s)</th>
                  <th>Latence (ms)</th>
                </tr>
              </thead>
              <tbody>
                @for (row of modelRows(); track row.name) {
                  <tr [class.row-highlight]="row.name === r.best_model" [class.row-missing]="!row.metrics">
                    <td class="mono" style="font-weight: 600;">
                      {{ row.name }}
                      @if (row.name === r.best_model) {
                        <span class="champ-star" title="Meilleur modèle">★</span>
                      }
                    </td>
                    @if (row.metrics; as m) {
                      <td class="mono">{{ m.mae_kg_ha ?? '—' }}</td>
                      <td class="mono">{{ m.rmse_kg_ha ?? '—' }}</td>
                      <td class="mono">{{ m.robust_rel_error_pct != null ? (m.robust_rel_error_pct + '%') : '—' }}</td>
                      <td class="mono">{{ m.r2 ?? '—' }}</td>
                      <td class="mono">
                        {{ m.interval_coverage != null ? ((m.interval_coverage * 100) | number: '1.1-1') + '%' : '—' }}
                      </td>
                      <td class="mono">{{ m.train_time_s ?? '—' }}</td>
                      <td class="mono">{{ m.inference_latency_ms ?? '—' }}</td>
                    } @else {
                      <td colspan="7" class="missing-note">
                        Non inclus dans le dernier run (mode rapide / dépendance optionnelle)
                      </td>
                    }
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>

        <!-- Horizon Comparison + Oriental Inter-Region + Ablation Bars -->
        <div class="two-col">
          <div class="stack-md">
            <section class="panel">
              <h3 class="section-title">Comparaison par horizon (6m / 3m / 1m)</h3>
              <div class="stack-sm">
                @for (h of horizonEntries(); track h.key) {
                  <div class="kv-row">
                    <span class="kv-label">{{ h.label }}</span>
                    <span class="mono kv-metrics">
                      MAE <strong>{{ h.metrics.mae_kg_ha }}</strong> kg/ha · R² <strong>{{ h.metrics.r2 }}</strong>
                    </span>
                  </div>
                }
              </div>
            </section>

            @if (hasInterRegion()) {
              <section class="panel inter-region-card">
                <div class="ir-head">
                  <h3 class="section-title" style="margin:0;">Test inter-région (spatial hold-out)</h3>
                  <span class="pill pill-warn">{{ r.inter_region_test['held_out_region'] }}</span>
                </div>
                <p class="panel-subtitle" style="margin-bottom: 12px;">
                  Évaluation sur une région totalement exclue de l'entraînement pour mesurer la généralisation géographique.
                </p>
                <div class="ir-stats">
                  <div>
                    <span>MAE</span>
                    <strong class="mono">{{ r.inter_region_test['mae_kg_ha'] }} kg/ha</strong>
                  </div>
                  <div>
                    <span>R²</span>
                    <strong class="mono">{{ r.inter_region_test['r2'] }}</strong>
                  </div>
                  <div>
                    <span>Couverture</span>
                    <strong class="mono">{{ interRegionCoveragePct() }}%</strong>
                  </div>
                </div>
              </section>
            }
          </div>

          <section class="panel">
            <h3 class="section-title">Étude d'ablation (MAE en kg/ha — plus bas = meilleur)</h3>
            <div class="ablation-list">
              @for (stage of ablationEntries(); track stage.key) {
                <div class="ab-row">
                  <div class="ab-top">
                    <span class="mono ab-key">{{ stage.key }}</span>
                    <span class="mono ab-val">
                      <strong>{{ stage.metrics.mae_kg_ha }}</strong> kg/ha · R² {{ stage.metrics.r2 }}
                    </span>
                  </div>
                  <div class="ab-track">
                    <div
                      class="ab-fill"
                      [class.ab-fill-best]="stage.isBest"
                      [style.width.%]="stage.widthPct"
                    ></div>
                  </div>
                </div>
              }
            </div>
          </section>
        </div>

        <!-- Morocco Regional / Variety / Irrigation Bias Tables -->
        <div class="three-col">
          @for (group of biasGroups(); track group.key) {
            <section class="panel">
              <h3 class="section-title">{{ group.title }}</h3>
              <div class="table-wrap">
                <table class="data-table">
                  <thead>
                    <tr>
                      <th>Groupe</th>
                      <th>MAE</th>
                      <th>Biais</th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (entry of group.entries; track entry.label) {
                      <tr>
                        <td>{{ entry.label }}</td>
                        <td class="mono">{{ entry.stats.mae_kg_ha }}</td>
                        <td
                          class="mono"
                          [class.bias-high]="abs(entry.stats.bias_pct) > 10"
                          [class.bias-ok]="abs(entry.stats.bias_pct) <= 10"
                          style="font-weight: 600;"
                        >
                          {{ entry.stats.bias_pct > 0 ? '+' : '' }}{{ entry.stats.bias_pct }}%
                        </td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            </section>
          }
        </div>
      } @else {
        <div class="empty-state panel">
          Rapport d'expérimentations indisponible via <code class="mono">GET /api/ml/experiments/summary</code>. Vérifiez que <code class="mono">yield-ml-worker</code> est démarré.
        </div>
      }
    </div>
  `,
  styles: [`
    .header-controls {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px;
    }

    .method-note {
      display: block;
    }

    .method-note-text {
      margin: 0;
    }

    .method-note-label {
      white-space: nowrap;
      margin-right: 4px;
    }

    .champ-star {
      color: var(--terracotta);
      margin-left: 4px;
    }

    .row-missing {
      color: var(--ink-muted);
      background: #FAF9F5;
    }

    .missing-note {
      font-style: italic;
      font-size: 12px;
      color: var(--ink-muted);
    }

    .two-col {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 20px;
      align-items: start;
    }

    .three-col {
      display: grid;
      grid-template-columns: repeat(3, minmax(0, 1fr));
      gap: 16px;
      align-items: start;
    }

    .kv-row {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 10px;
      padding: 10px 12px;
      border-radius: var(--radius-sm);
      border: 1px solid var(--border);
      background: var(--bg);
      font-size: 12.5px;
    }

    .kv-label {
      font-weight: 600;
      color: var(--ink-secondary);
    }

    .kv-metrics {
      font-size: 12px;
    }

    .inter-region-card {
      border-color: var(--terracotta-border);
      background: #FFFBF6;
    }

    .ir-head {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
      margin-bottom: 6px;
    }

    .ir-stats {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 10px;
    }

    .ir-stats > div {
      background: #FFFFFF;
      border: 1px solid var(--terracotta-border);
      border-radius: var(--radius-sm);
      padding: 9px 11px;
      display: flex;
      flex-direction: column;
      gap: 2px;
    }

    .ir-stats span {
      font-size: 11px;
      color: var(--ink-muted);
    }

    .ir-stats strong {
      font-size: 14px;
      color: var(--terracotta-deep);
    }

    .ablation-list {
      display: flex;
      flex-direction: column;
      gap: 12px;
    }

    .ab-top {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: 8px;
      margin-bottom: 5px;
      font-size: 12px;
    }

    .ab-key {
      font-weight: 600;
      color: var(--ink-secondary);
    }

    .ab-val {
      color: var(--ink-muted);
      font-size: 11.5px;
    }

    .ab-track {
      height: 12px;
      border-radius: 999px;
      background: var(--surface-sunk);
      overflow: hidden;
    }

    .ab-fill {
      height: 100%;
      border-radius: 999px;
      background: #8DA594;
    }

    .ab-fill-best {
      background: var(--olive-800);
    }

    .bias-high {
      color: var(--terracotta-deep);
    }

    .bias-ok {
      color: var(--olive-800);
    }

    @media (max-width: 1024px) {
      .two-col,
      .three-col {
        grid-template-columns: 1fr;
      }
    }
  `],
})
export class MlLabTabComponent {
  readonly auth = inject(AuthService);
  private readonly api = inject(OliveApiService);

  readonly report = input<ExperimentsReport | null>(null);
  readonly refreshRequested = output<void>();

  readonly busy = signal(false);
  readonly trainMsg = signal<{ kind: 'ok' | 'err'; text: string } | null>(null);

  readonly isSyntheticDisaggregation = computed(() => {
    const r = this.report();
    if (!r) return false;
    return Boolean(
      r.synthetic_disaggregation ||
        r.is_synthetic_parcel_disaggregation ||
        r.data_source_note ||
        r.dataset_version?.toLowerCase().includes('morocco') ||
        r.dataset_version?.toLowerCase().includes('synth')
    );
  });

  readonly modelRows = computed(() => {
    const comparison = this.report()?.model_comparison ?? {};
    const orderedKeys = Array.from(
      new Set([...PREFERRED_MODEL_ORDER, ...Object.keys(comparison)])
    );
    return orderedKeys.map((name) => ({
      name,
      metrics: comparison[name] ?? null,
    }));
  });

  readonly horizonEntries = computed(() => {
    const map = this.report()?.horizon_comparison ?? {};
    return Object.entries(map).map(([key, metrics]) => ({
      key,
      label: key.replaceAll('_', ' '),
      metrics,
    }));
  });

  readonly hasInterRegion = computed(() => {
    const test = this.report()?.inter_region_test;
    return Boolean(test && Object.keys(test).length > 0);
  });

  readonly interRegionCoveragePct = computed(() => {
    const cov = Number(this.report()?.inter_region_test?.['interval_coverage'] ?? 0);
    return (cov * 100).toFixed(1);
  });

  readonly ablationEntries = computed(() => {
    const map = this.report()?.ablation_study ?? {};
    const entries = Object.entries(map);
    const maxMae = Math.max(...entries.map(([, m]) => m.mae_kg_ha ?? 0), 1);
    const minMae = Math.min(...entries.map(([, m]) => m.mae_kg_ha ?? Infinity));
    return entries.map(([key, metrics]) => ({
      key,
      metrics,
      isBest: (metrics.mae_kg_ha ?? Infinity) === minMae,
      widthPct: Math.max(6, ((metrics.mae_kg_ha ?? 0) / maxMae) * 100),
    }));
  });

  readonly biasGroups = computed(() => {
    const analysis = this.report()?.bias_analysis ?? {};
    const specs: Array<{ key: string; title: string }> = [
      { key: 'by_region', title: 'Biais par région (Maroc)' },
      { key: 'by_variety', title: 'Biais par variété' },
      { key: 'by_irrigation_mode', title: 'Biais par irrigation' },
    ];
    return specs.map((s) => ({
      key: s.key,
      title: s.title,
      entries: Object.entries(analysis[s.key] ?? {}).map(([label, stats]: [string, BiasMetrics]) => ({
        label,
        stats,
      })),
    }));
  });

  abs(val: number): number {
    return Math.abs(val);
  }

  async triggerRetrain(): Promise<void> {
    this.busy.set(true);
    this.trainMsg.set(null);
    try {
      const resp = await this.api.triggerTraining({
        fast_mode: false,
        allow_live_fetch: true,
      });
      this.trainMsg.set({
        kind: 'ok',
        text: `Pipeline lancé (${resp.status}) : Optuna + XGBoost/CatBoost + ResMLP PyTorch + MLflow.`,
      });
    } catch (err) {
      this.trainMsg.set({ kind: 'err', text: this.api.extractErrorMessage(err) });
    } finally {
      this.busy.set(false);
    }
  }
}
