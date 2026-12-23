import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DecimalPipe } from '@angular/common';
import { DataProvenance, Forecast, Parcel } from '../core/models';
import { OliveApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';

@Component({
  selector: 'app-forecasts-tab',
  standalone: true,
  imports: [FormsModule, DecimalPipe],
  template: `
    <div class="stack-lg">
      @if (auth.canRequestForecast()) {
        <section class="panel">
          <div class="panel-header">
            <div>
              <h2 class="panel-title">Déclencher une prévision IA asynchrone</h2>
              <p class="panel-subtitle">
                Filtrage temporel strict <code class="mono">&lt; forecastDate</code> anti-fuite, réponse <code class="mono">202 Accepted</code> et suivi en direct.
              </p>
            </div>
            <div class="horizon-pills" role="group" aria-label="Sélection rapide d'horizon">
              <button type="button" class="horizon-pill" (click)="applyHorizon(6)">6 mois</button>
              <button type="button" class="horizon-pill" (click)="applyHorizon(3)">3 mois</button>
              <button type="button" class="horizon-pill" (click)="applyHorizon(1)">1 mois</button>
            </div>
          </div>

          <form (ngSubmit)="requestForecast()" class="fc-form">
            <div class="field span-2">
              <label for="fc-parcel">Parcelle</label>
              <select
                id="fc-parcel"
                name="parcelId"
                class="select"
                [ngModel]="parcelId()"
                (ngModelChange)="onParcelChange($event)"
                required
              >
                @for (p of parcels(); track p.id) {
                  <option [value]="p.id">{{ p.name }} — {{ p.variety }} ({{ p.irrigationMode }})</option>
                }
              </select>
            </div>

            <div class="field">
              <label for="fc-campaign">Campagne</label>
              <input id="fc-campaign" name="campaign" type="number" class="input mono" [(ngModel)]="campaign" required />
            </div>

            <div class="field">
              <label for="fc-date">Date de prévision</label>
              <input id="fc-date" name="forecastDate" type="date" class="input mono" [(ngModel)]="forecastDate" required />
            </div>

            <div class="form-footer">
              <span class="hint-text">Sources : NASA POWER · Sentinel-2 · WaPOR · Historique validé</span>
              <button type="submit" class="btn btn-primary" [disabled]="busy() || parcels().length === 0">
                @if (busy()) {
                  <span class="spinner"></span>
                  <span>Inférence en cours…</span>
                } @else {
                  <span>Lancer la prévision IA</span>
                }
              </button>
            </div>
          </form>

          @if (statusMsg()) {
            <div class="banner banner-info" style="margin-top: 12px;">
              @if (busy()) {
                <span class="spinner"></span>
              }
              <span>{{ statusMsg() }}</span>
            </div>
          }
          @if (errorMsg()) {
            <div class="banner banner-error" style="margin-top: 12px;">
              <span>{{ errorMsg() }}</span>
            </div>
          }
        </section>
      }

      <div class="fc-layout">
        <!-- Forecast history list -->
        <aside class="panel">
          <div class="panel-header" style="margin-bottom: 12px;">
            <h3 class="section-title" style="margin:0;">Historique ({{ forecasts().length }})</h3>
            <button type="button" class="btn btn-ghost btn-sm" (click)="refreshRequested.emit()">Actualiser</button>
          </div>

          <div class="fc-list">
            @for (f of forecasts(); track f.requestId) {
              <button
                type="button"
                class="fc-item"
                [class.fc-item-active]="activeForecast()?.requestId === f.requestId"
                (click)="selectedId.set(f.requestId)"
              >
                <div class="fc-item-top">
                  <strong>{{ parcelName(f.parcelId) }}</strong>
                  <span
                    class="pill"
                    [class.pill-ok]="f.status === 'COMPLETED'"
                    [class.pill-danger]="f.status === 'FAILED'"
                    [class.pill-warn]="f.status === 'PENDING'"
                  >
                    {{ f.status }}
                  </span>
                </div>
                <div class="fc-item-meta mono">
                  Camp. {{ f.campaign }} · {{ f.forecastDate }}
                </div>
                @if (f.estimateKgHa !== null) {
                  <div class="fc-item-val mono">
                    {{ f.estimateKgHa | number: '1.0-0' }} kg/ha
                    <small>[{{ f.lowerKgHa | number: '1.0-0' }} – {{ f.upperKgHa | number: '1.0-0' }}]</small>
                  </div>
                }
              </button>
            } @empty {
              <div class="empty-state">Aucune prévision enregistrée.</div>
            }
          </div>
        </aside>

        <!-- Detail view: Conformal Interval Bar + SHAP -->
        <section class="panel">
          @if (activeForecast(); as fc) {
            <div class="detail-head">
              <div>
                <h3 class="panel-title">Prévision & explicabilité SHAP</h3>
                <p class="panel-subtitle mono">
                  Modèle: <strong>{{ fc.modelVersion }}</strong> · Dataset: <strong>{{ fc.datasetVersion }}</strong> · Latence: <strong>{{ fc.durationMs ?? '—' }} ms</strong>
                </p>
                <div class="prov-row" aria-label="Provenance des données">
                  @for (badge of provenanceBadges(); track badge.key) {
                    <span
                      class="prov-badge mono"
                      [class.prov-live]="badge.status === 'LIVE'"
                      [class.prov-fallback]="badge.status === 'FALLBACK'"
                      [class.prov-proxy]="badge.status === 'PROXY'"
                    >
                      {{ badge.label }}: <strong>{{ badge.status }}</strong>
                    </span>
                  }
                </div>
              </div>
              <span class="pill pill-olive mono">
                Confiance conforme {{ ((fc.confidence ?? 0.9) * 100) | number: '1.0-0' }}%
              </span>
            </div>

            @if (fc.status === 'COMPLETED' && fc.estimateKgHa !== null) {
              <!-- Visual 90% Conformal Interval Bar -->
              <div class="interval-card">
                <div class="interval-numbers">
                  <div class="iv-stat">
                    <span>Borne basse (P5)</span>
                    <strong class="mono">{{ fc.lowerKgHa | number: '1.0-0' }} <small>kg/ha</small></strong>
                  </div>
                  <div class="iv-stat iv-center">
                    <span>Estimation médiane</span>
                    <strong class="mono">{{ fc.estimateKgHa | number: '1.0-0' }} <small>kg/ha</small></strong>
                  </div>
                  <div class="iv-stat iv-right">
                    <span>Borne haute (P95)</span>
                    <strong class="mono">{{ fc.upperKgHa | number: '1.0-0' }} <small>kg/ha</small></strong>
                  </div>
                </div>

                <div class="iv-track-wrap" aria-label="Barre d'intervalle conforme à 90%">
                  <div class="iv-track">
                    <div
                      class="iv-band"
                      [style.left.%]="intervalMetrics().bandLeftPct"
                      [style.width.%]="intervalMetrics().bandWidthPct"
                    ></div>
                    <div
                      class="iv-marker"
                      [style.left.%]="intervalMetrics().estPct"
                      [title]="'Estimation : ' + fc.estimateKgHa.toFixed(0) + ' kg/ha'"
                    ></div>
                  </div>
                  <div class="iv-scale mono">
                    <span>{{ intervalMetrics().scaleMin | number: '1.0-0' }}</span>
                    <span>Largeur CQR : {{ intervalMetrics().width | number: '1.0-0' }} kg/ha</span>
                    <span>{{ intervalMetrics().scaleMax | number: '1.0-0' }} kg/ha</span>
                  </div>
                </div>
              </div>

              <!-- Horizontal Bidirectional SHAP Driver Chart -->
              <div class="shap-section">
                <div class="shap-head">
                  <h4 class="section-title" style="margin:0;">Facteurs SHAP (impact en kg/ha)</h4>
                  <div class="shap-legend">
                    <span><i class="dot dot-pos"></i> Haussier</span>
                    <span><i class="dot dot-neg"></i> Baissier</span>
                  </div>
                </div>

                @if (fc.explanations.length > 0) {
                  <div class="shap-list">
                    @for (item of sortedExplanations(); track item.featureName) {
                      <div class="shap-row">
                        <span class="shap-name mono" [title]="item.featureName">{{ item.featureName }}</span>
                        <div class="shap-track">
                          <div class="shap-zero"></div>
                          @if (item.shapValue >= 0) {
                            <div
                              class="shap-bar shap-pos"
                              [style.left.%]="50"
                              [style.width.%]="shapHalfPct(item.shapValue)"
                            ></div>
                          } @else {
                            <div
                              class="shap-bar shap-neg"
                              [style.right.%]="50"
                              [style.width.%]="shapHalfPct(item.shapValue)"
                            ></div>
                          }
                        </div>
                        <span
                          class="shap-val mono"
                          [class.val-pos]="item.shapValue >= 0"
                          [class.val-neg]="item.shapValue < 0"
                        >
                          {{ item.shapValue >= 0 ? '+' : '' }}{{ item.shapValue | number: '1.1-1' }}
                        </span>
                      </div>
                    }
                  </div>
                } @else {
                  <div class="empty-state">Aucune explication SHAP attachée à cette prévision.</div>
                }
              </div>

              <!-- Agronomic non-guarantee disclaimer -->
              <div class="banner banner-warn">
                <strong>Avertissement agronomique :</strong>
                <span>{{ fc.disclaimer || 'Prévision statistique avec intervalle de prédiction conforme — sans garantie de rendement.' }}</span>
              </div>
            } @else {
              <div class="pending-box">
                <span class="pill" [class.pill-warn]="fc.status === 'PENDING'" [class.pill-danger]="fc.status === 'FAILED'">
                  {{ fc.status }}
                </span>
                <p>
                  @if (fc.status === 'PENDING') {
                    Calcul asynchrone en cours sur le worker ML Python (RabbitMQ). Actualisation automatique active.
                  } @else {
                    Échec de l'inférence : <code class="mono">{{ fc.errorCode || 'UNKNOWN_ERROR' }}</code>
                  }
                </p>
              </div>
            }
          } @else {
            <div class="empty-state">
              Sélectionnez une prévision dans l'historique pour consulter son intervalle conforme à 90 % et ses facteurs SHAP.
            </div>
          }
        </section>
      </div>
    </div>
  `,
  styles: [`
    .horizon-pills {
      display: inline-flex;
      gap: 4px;
      padding: 3px;
      border-radius: 999px;
      background: var(--surface-alt);
      border: 1px solid var(--border);
    }

    .horizon-pill {
      padding: 5px 12px;
      border-radius: 999px;
      border: 1px solid transparent;
      background: transparent;
      font-size: 12px;
      font-weight: 600;
      color: var(--ink-secondary);
      cursor: pointer;
      transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;
    }

    .horizon-pill:hover {
      background: var(--surface);
      border-color: var(--border-strong);
      color: var(--olive-800);
    }

    .fc-form {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      gap: 14px;
    }

    .span-2 {
      grid-column: span 2;
    }

    .form-footer {
      grid-column: 1 / -1;
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: center;
      gap: 12px;
      padding-top: 4px;
    }

    .hint-text {
      font-size: 12px;
      color: var(--ink-muted);
    }

    .fc-layout {
      display: grid;
      grid-template-columns: minmax(260px, 0.9fr) minmax(0, 1.9fr);
      gap: 20px;
      align-items: start;
    }

    .fc-list {
      display: flex;
      flex-direction: column;
      gap: 8px;
      max-height: 480px;
      overflow-y: auto;
    }

    .fc-item {
      width: 100%;
      text-align: left;
      padding: 11px 12px;
      border-radius: var(--radius-sm);
      border: 1px solid var(--border);
      background: var(--bg);
      cursor: pointer;
      transition: background-color 0.14s ease, border-color 0.14s ease;
    }

    .fc-item:hover {
      background: var(--sage-soft);
    }

    .fc-item-active {
      background: var(--sage-soft);
      border-color: var(--olive-800);
      box-shadow: inset 3px 0 0 var(--olive-800);
    }

    .fc-item-top {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
      font-size: 12.5px;
    }

    .fc-item-meta {
      margin-top: 4px;
      font-size: 11px;
      color: var(--ink-muted);
    }

    .fc-item-val {
      margin-top: 4px;
      font-size: 13px;
      font-weight: 700;
      color: var(--olive-800);
    }

    .fc-item-val small {
      font-weight: 500;
      color: var(--ink-muted);
    }

    .detail-head {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
      padding-bottom: 14px;
      border-bottom: 1px solid var(--border);
      margin-bottom: 18px;
    }

    .prov-row {
      display: flex;
      flex-wrap: wrap;
      gap: 6px;
      margin-top: 8px;
    }

    .prov-badge {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      padding: 2px 8px;
      border-radius: 999px;
      font-size: 10.5px;
      letter-spacing: 0.02em;
      border: 1px solid var(--border);
      background: var(--surface-alt);
      color: var(--ink-secondary);
    }

    .prov-live {
      background: rgba(62, 123, 79, 0.12);
      border-color: rgba(62, 123, 79, 0.45);
      color: #215732;
    }

    .prov-fallback {
      background: rgba(196, 126, 36, 0.14);
      border-color: rgba(196, 126, 36, 0.5);
      color: #7a4b0b;
    }

    .prov-proxy {
      background: rgba(96, 108, 124, 0.12);
      border-color: rgba(96, 108, 124, 0.4);
      color: #3e4856;
    }

    /* 90% Conformal Interval visual bar */
    .interval-card {
      background: var(--bg);
      border: 1px solid var(--border);
      border-top: 3px solid var(--olive-800);
      border-radius: var(--radius-md);
      padding: 18px 20px;
      margin-bottom: 22px;
    }

    .interval-numbers {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 12px;
      margin-bottom: 18px;
    }

    .iv-stat {
      display: flex;
      flex-direction: column;
      gap: 2px;
    }

    .iv-stat span {
      font-size: 11.5px;
      font-weight: 500;
      color: var(--ink-muted);
    }

    .iv-stat strong {
      font-size: 19px;
      color: var(--ink);
      font-variant-numeric: tabular-nums;
    }

    .iv-stat small {
      font-size: 11.5px;
      font-weight: 500;
      color: var(--ink-muted);
    }

    .iv-center {
      text-align: center;
    }

    .iv-center strong {
      font-size: 28px;
      font-weight: 800;
      letter-spacing: -0.025em;
      color: var(--olive-900);
    }

    .iv-right {
      text-align: right;
    }

    .iv-track {
      position: relative;
      height: 22px;
      border-radius: 999px;
      background: var(--surface-sunk);
      border: 1px solid var(--border);
      overflow: visible;
    }

    .iv-band {
      position: absolute;
      top: 2px;
      bottom: 2px;
      border-radius: 999px;
      background: linear-gradient(90deg, rgba(62, 99, 73, 0.28), rgba(62, 99, 73, 0.58), rgba(62, 99, 73, 0.28));
      border: 1.5px solid var(--olive-700);
    }

    .iv-marker {
      position: absolute;
      top: -6px;
      bottom: -6px;
      width: 4px;
      margin-left: -2px;
      border-radius: 2px;
      background: var(--olive-900);
      box-shadow: 0 0 0 2px #FFFFFF, 0 1px 4px rgba(30, 51, 36, 0.3);
    }

    .iv-scale {
      display: flex;
      justify-content: space-between;
      margin-top: 8px;
      font-size: 11px;
      color: var(--ink-muted);
    }

    /* SHAP bidirectional bar chart */
    .shap-section {
      margin-bottom: 18px;
    }

    .shap-head {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 12px;
    }

    .shap-legend {
      display: flex;
      gap: 12px;
      font-size: 11.5px;
      color: var(--ink-secondary);
    }

    .shap-legend span {
      display: inline-flex;
      align-items: center;
      gap: 5px;
    }

    .dot {
      width: 9px;
      height: 9px;
      border-radius: 2px;
      display: inline-block;
    }

    .dot-pos {
      background: var(--olive-700);
    }

    .dot-neg {
      background: var(--terracotta-deep);
    }

    .shap-list {
      display: flex;
      flex-direction: column;
      gap: 8px;
    }

    .shap-row {
      display: grid;
      grid-template-columns: minmax(120px, 1.3fr) minmax(120px, 2.2fr) 74px;
      align-items: center;
      gap: 10px;
      font-size: 12px;
    }

    .shap-name {
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      color: var(--ink-secondary);
      font-size: 11.5px;
    }

    .shap-track {
      position: relative;
      height: 18px;
      background: var(--surface-alt);
      border-radius: 4px;
    }

    .shap-zero {
      position: absolute;
      left: 50%;
      top: 0;
      bottom: 0;
      width: 1.5px;
      background: var(--border-strong);
      z-index: 1;
    }

    .shap-bar {
      position: absolute;
      top: 3px;
      bottom: 3px;
      border-radius: 3px;
    }

    .shap-pos {
      background: var(--olive-700);
    }

    .shap-neg {
      background: var(--terracotta);
    }

    .shap-val {
      text-align: right;
      font-weight: 700;
      font-size: 12px;
    }

    .val-pos {
      color: var(--olive-800);
    }

    .val-neg {
      color: var(--terracotta-deep);
    }

    .pending-box {
      padding: 40px 20px;
      text-align: center;
      color: var(--ink-secondary);
    }

    @media (max-width: 960px) {
      .fc-layout {
        grid-template-columns: 1fr;
      }
      .fc-form {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
      .span-2 {
        grid-column: span 2;
      }
    }

    @media (max-width: 560px) {
      .fc-form,
      .interval-numbers {
        grid-template-columns: 1fr;
      }
      .span-2 {
        grid-column: span 1;
      }
      .iv-center,
      .iv-right {
        text-align: left;
      }
      .shap-row {
        grid-template-columns: 100px 1fr 60px;
      }
    }
  `],
})
export class ForecastsTabComponent {
  readonly auth = inject(AuthService);
  private readonly api = inject(OliveApiService);

  readonly parcels = input.required<Parcel[]>();
  readonly selectedParcel = input<Parcel | null>(null);
  readonly forecasts = input.required<Forecast[]>();

  readonly selectParcel = output<Parcel>();
  readonly refreshRequested = output<void>();

  readonly parcelId = signal('');
  readonly selectedId = signal<string | null>(null);
  campaign = 2026;
  forecastDate = '2026-08-15';

  readonly busy = signal(false);
  readonly statusMsg = signal<string | null>(null);
  readonly errorMsg = signal<string | null>(null);

  readonly activeForecast = computed<Forecast | null>(() => {
    const id = this.selectedId();
    return this.forecasts().find((f) => f.requestId === id) ?? this.forecasts()[0] ?? null;
  });

  readonly provenanceBadges = computed<Array<{ key: string; label: string; status: DataProvenance }>>(() => {
    const map = this.activeForecast()?.sourceProvenance ?? {};
    const defs: Array<{ key: string; label: string }> = [
      { key: 'NASA_POWER', label: 'NASA POWER' },
      { key: 'SENTINEL2', label: 'Sentinel-2' },
      { key: 'WAPOR', label: 'WaPOR v3' },
    ];
    return defs.map(({ key, label }) => ({
      key,
      label,
      status: map[key] ?? 'PROXY',
    }));
  });

  readonly sortedExplanations = computed(() => {
    const list = this.activeForecast()?.explanations ?? [];
    return [...list].sort((a, b) => Math.abs(b.shapValue) - Math.abs(a.shapValue));
  });

  private readonly maxAbsShap = computed(() => {
    const list = this.activeForecast()?.explanations ?? [];
    if (list.length === 0) return 1;
    return Math.max(...list.map((e) => Math.abs(e.shapValue)), 1);
  });

  readonly intervalMetrics = computed(() => {
    const fc = this.activeForecast();
    const est = fc?.estimateKgHa ?? 0;
    const low = fc?.lowerKgHa ?? Math.max(0, est - 500);
    const high = fc?.upperKgHa ?? est + 500;
    const width = Math.max(0, high - low);
    const pad = Math.max(300, width * 0.25);
    const scaleMin = Math.max(0, Math.floor((low - pad) / 100) * 100);
    const scaleMax = Math.ceil((high + pad) / 100) * 100;
    const span = Math.max(1, scaleMax - scaleMin);
    return {
      scaleMin,
      scaleMax,
      width,
      bandLeftPct: Math.max(0, ((low - scaleMin) / span) * 100),
      bandWidthPct: Math.min(100, Math.max(4, ((high - low) / span) * 100)),
      estPct: Math.min(99, Math.max(1, ((est - scaleMin) / span) * 100)),
    };
  });

  constructor() {
    effect(() => {
      const sp = this.selectedParcel();
      if (sp) {
        this.parcelId.set(sp.id);
      } else if (!this.parcelId() && this.parcels().length > 0) {
        this.parcelId.set(this.parcels()[0].id);
      }
    });
  }

  onParcelChange(id: string): void {
    this.parcelId.set(id);
    const p = this.parcels().find((item) => item.id === id);
    if (p) this.selectParcel.emit(p);
  }

  applyHorizon(monthsBefore: 6 | 3 | 1): void {
    const month = 11 - monthsBefore;
    this.forecastDate = `${this.campaign}-${String(month).padStart(2, '0')}-15`;
  }

  parcelName(id: string): string {
    return this.parcels().find((p) => p.id === id)?.name ?? id.slice(0, 8);
  }

  shapHalfPct(val: number): number {
    return Math.min(48, Math.max(2, (Math.abs(val) / this.maxAbsShap()) * 48));
  }

  async requestForecast(): Promise<void> {
    const targetId = this.parcelId() || this.parcels()[0]?.id;
    if (!targetId) return;

    this.busy.set(true);
    this.errorMsg.set(null);
    this.statusMsg.set('Assemblage anti-fuite des features et publication sur RabbitMQ…');

    try {
      const accepted = await this.api.requestForecast({
        parcelId: targetId,
        campaign: Number(this.campaign),
        forecastDate: this.forecastDate,
      });

      this.selectedId.set(accepted.requestId);
      this.statusMsg.set(
        `Requête acceptée (202 Accepted · ${accepted.requestId.slice(0, 8)}) — attente du worker ML…`
      );
      this.refreshRequested.emit();

      // Poll up to 12 × 1.5s = 18s
      for (let attempt = 0; attempt < 12; attempt++) {
        await new Promise((resolve) => setTimeout(resolve, 1500));
        const res = await this.api.getForecastById(accepted.requestId);
        if (res.status !== 'PENDING') {
          this.statusMsg.set(
            res.status === 'COMPLETED'
              ? `Prévision terminée : ${res.estimateKgHa?.toFixed(1)} kg/ha (${res.modelVersion}, ${res.durationMs ?? '—'} ms).`
              : `Prévision échouée : ${res.errorCode ?? 'Erreur worker ML'}`
          );
          break;
        }
        this.statusMsg.set(`Statut PENDING — tentative ${attempt + 2}/12…`);
      }

      this.refreshRequested.emit();
    } catch (err) {
      this.errorMsg.set(this.api.extractErrorMessage(err));
      this.statusMsg.set(null);
    } finally {
      this.busy.set(false);
    }
  }
}
