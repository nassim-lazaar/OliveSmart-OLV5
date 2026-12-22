import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DecimalPipe } from '@angular/common';
import { Harvest, Parcel } from '../core/models';
import { OliveApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';

@Component({
  selector: 'app-harvests-tab',
  standalone: true,
  imports: [FormsModule, DecimalPipe],
  template: `
    <div class="stack-lg">
      <!-- Declaration Card -->
      <section class="panel">
        <div class="panel-header">
          <div>
            <h2 class="panel-title">Déclarer une récolte</h2>
            <p class="panel-subtitle">
              Contrôle automatique de plausibilité : <span class="mono">100 – 25 000 kg/ha</span> (service <code class="mono">harvest-record-service</code>).
            </p>
          </div>
          @if (selectedParcel(); as sp) {
            <span class="pill pill-olive">Parcelle active : {{ sp.name }}</span>
          }
        </div>

        <form (ngSubmit)="declare()" class="harvest-form">
          <div class="field span-2">
            <label for="hv-parcel">Parcelle</label>
            <select
              id="hv-parcel"
              name="parcelId"
              class="select"
              [ngModel]="parcelId()"
              (ngModelChange)="onParcelChange($event)"
              required
            >
              @for (p of parcels(); track p.id) {
                <option [value]="p.id">{{ p.name }} ({{ p.areaHa }} ha · {{ p.region }})</option>
              }
            </select>
          </div>

          <div class="field">
            <label for="hv-campaign">Campagne</label>
            <input
              id="hv-campaign"
              name="campaign"
              type="number"
              class="input mono"
              [(ngModel)]="campaign"
              required
            />
          </div>

          <div class="field">
            <label for="hv-date">Date de récolte</label>
            <input
              id="hv-date"
              name="harvestDate"
              type="date"
              class="input mono"
              [(ngModel)]="harvestDate"
              required
            />
          </div>

          <div class="field">
            <label for="hv-qty">
              <span>Quantité (kg)</span>
            </label>
            <input
              id="hv-qty"
              name="quantityKg"
              type="number"
              min="1"
              class="input mono"
              [ngModel]="quantityKg()"
              (ngModelChange)="quantityKg.set(+$event || 0)"
              required
            />
          </div>

          <div class="preview-strip">
            <div class="preview-box" [class.preview-warn]="!isYieldPlausible()">
              <span class="preview-label">Aperçu rendement</span>
              <strong class="mono">
                @if (previewYieldKgHa() !== null) {
                  {{ previewYieldKgHa() | number: '1.0-1' }} kg/ha
                } @else {
                  —
                }
              </strong>
              <span class="preview-status">
                @if (previewYieldKgHa() === null) {
                  Saisissez une quantité positive
                } @else if (isYieldPlausible()) {
                  Plage agronomique plausible
                } @else {
                  Hors borne (100 – 25 000 kg/ha)
                }
              </span>
            </div>

            <button
              type="submit"
              class="btn btn-primary"
              [disabled]="busy() || parcels().length === 0"
            >
              @if (busy()) {
                <span class="spinner"></span>
              }
              Enregistrer la déclaration
            </button>
          </div>
        </form>

        @if (feedback(); as fb) {
          <div class="banner" [class.banner-ok]="fb.kind === 'ok'" [class.banner-error]="fb.kind === 'err'" style="margin-top: 14px;">
            {{ fb.text }}
          </div>
        }
      </section>

      <!-- History & Validation Queue -->
      <section class="panel">
        <div class="panel-header">
          <div>
            <h3 class="panel-title">Historique et file de validation ({{ harvests().length }})</h3>
            <p class="panel-subtitle">
              La validation publie <code class="mono">harvest.validated</code> sur RabbitMQ pour mettre à jour les plans et features.
            </p>
          </div>
          <div class="counts-row">
            <span class="pill pill-warn">{{ countByStatus('DECLARED') }} en attente</span>
            <span class="pill pill-ok">{{ countByStatus('VALIDATED') }} validées</span>
            <span class="pill pill-danger">{{ countByStatus('REJECTED') }} rejetées</span>
          </div>
        </div>

        @if (harvests().length > 0) {
          <div class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th>Campagne</th>
                  <th>Parcelle</th>
                  <th>Date</th>
                  <th>Quantité (kg)</th>
                  <th>Rendement (kg/ha)</th>
                  <th>Déclarant</th>
                  <th>Statut</th>
                  @if (auth.canValidateHarvest()) {
                    <th>Action</th>
                  }
                </tr>
              </thead>
              <tbody>
                @for (h of harvests(); track h.id) {
                  <tr>
                    <td class="mono" style="font-weight: 600;">{{ h.campaign }}</td>
                    <td>{{ parcelName(h.parcelId) }}</td>
                    <td class="mono">{{ h.harvestDate }}</td>
                    <td class="mono">{{ h.quantityKg | number: '1.0-0' }}</td>
                    <td class="mono" style="font-weight: 700; color: var(--olive-800);">
                      {{ h.yieldKgHa | number: '1.1-1' }}
                    </td>
                    <td>{{ h.declaredBy }}</td>
                    <td>
                      <span
                        class="pill"
                        [class.pill-ok]="h.status === 'VALIDATED'"
                        [class.pill-danger]="h.status === 'REJECTED'"
                        [class.pill-warn]="h.status === 'DECLARED'"
                      >
                        {{ statusLabel(h.status) }}
                      </span>
                    </td>
                    @if (auth.canValidateHarvest()) {
                      <td>
                        @if (h.status === 'DECLARED') {
                          <div class="action-btns">
                            <button
                              type="button"
                              class="btn btn-approve btn-sm"
                              [disabled]="busy()"
                              (click)="validate(h.id)"
                            >
                              Valider
                            </button>
                            <button
                              type="button"
                              class="btn btn-danger btn-sm"
                              [disabled]="busy()"
                              (click)="reject(h.id)"
                            >
                              Rejeter
                            </button>
                          </div>
                        } @else {
                          <span class="muted-dash">—</span>
                        }
                      </td>
                    }
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <div class="empty-state">Aucune récolte déclarée pour le moment.</div>
        }
      </section>
    </div>
  `,
  styles: [`
    .harvest-form {
      display: grid;
      grid-template-columns: repeat(5, minmax(0, 1fr));
      gap: 14px;
    }

    .span-2 {
      grid-column: span 2;
    }

    .preview-strip {
      grid-column: 1 / -1;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 12px;
      padding-top: 6px;
    }

    .preview-box {
      display: inline-flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: 10px;
      padding: 8px 14px;
      border-radius: var(--radius-sm);
      border: 1px solid var(--ok-border);
      background: var(--ok-bg);
      color: var(--ok);
      font-size: 12.5px;
    }

    .preview-box strong {
      font-size: 15px;
    }

    .preview-warn {
      border-color: var(--terracotta-border);
      background: var(--terracotta-bg);
      color: var(--terracotta-deep);
    }

    .preview-label {
      font-weight: 600;
    }

    .preview-status {
      font-size: 11.5px;
      opacity: 0.9;
    }

    .counts-row {
      display: flex;
      flex-wrap: wrap;
      gap: 6px;
    }

    .action-btns {
      display: flex;
      gap: 6px;
    }

    .muted-dash {
      color: var(--ink-muted);
    }

    @media (max-width: 900px) {
      .harvest-form {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
      .span-2 {
        grid-column: span 2;
      }
    }

    @media (max-width: 560px) {
      .harvest-form {
        grid-template-columns: 1fr;
      }
      .span-2 {
        grid-column: span 1;
      }
    }
  `],
})
export class HarvestsTabComponent {
  readonly auth = inject(AuthService);
  private readonly api = inject(OliveApiService);

  readonly parcels = input.required<Parcel[]>();
  readonly selectedParcel = input<Parcel | null>(null);
  readonly harvests = input.required<Harvest[]>();

  readonly selectParcel = output<Parcel>();
  readonly refreshRequested = output<void>();

  readonly parcelId = signal('');
  readonly quantityKg = signal(45000);
  campaign = 2026;
  harvestDate = '2026-11-18';

  readonly busy = signal(false);
  readonly feedback = signal<{ kind: 'ok' | 'err'; text: string } | null>(null);

  readonly activeParcel = computed(() =>
    this.parcels().find((p) => p.id === this.parcelId()) ?? this.parcels()[0] ?? null
  );

  readonly previewYieldKgHa = computed(() => {
    const p = this.activeParcel();
    const qty = this.quantityKg();
    if (!p || p.areaHa <= 0 || qty <= 0) return null;
    return qty / p.areaHa;
  });

  readonly isYieldPlausible = computed(() => {
    const y = this.previewYieldKgHa();
    if (y === null) return true;
    return y >= 100 && y <= 25000;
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

  parcelName(id: string): string {
    return this.parcels().find((p) => p.id === id)?.name ?? id.slice(0, 8);
  }

  countByStatus(status: Harvest['status']): number {
    return this.harvests().filter((h) => h.status === status).length;
  }

  statusLabel(status: Harvest['status']): string {
    switch (status) {
      case 'VALIDATED':
        return 'VALIDATED';
      case 'REJECTED':
        return 'REJECTED';
      default:
        return 'DECLARED';
    }
  }

  async declare(): Promise<void> {
    const target = this.activeParcel();
    if (!target) return;

    this.busy.set(true);
    this.feedback.set(null);
    try {
      const res = await this.api.declareHarvest({
        parcelId: target.id,
        campaign: Number(this.campaign),
        harvestDate: this.harvestDate,
        quantityKg: Number(this.quantityKg()),
      });
      this.feedback.set({
        kind: 'ok',
        text: `Récolte enregistrée (${res.yieldKgHa.toFixed(1)} kg/ha) — statut DECLARED en attente de validation.`,
      });
      this.refreshRequested.emit();
    } catch (err) {
      this.feedback.set({ kind: 'err', text: this.api.extractErrorMessage(err) });
    } finally {
      this.busy.set(false);
    }
  }

  async validate(id: string): Promise<void> {
    this.busy.set(true);
    this.feedback.set(null);
    try {
      await this.api.validateHarvest(id);
      this.feedback.set({
        kind: 'ok',
        text: 'Récolte validée — événement harvest.validated publié sur RabbitMQ.',
      });
      this.refreshRequested.emit();
    } catch (err) {
      this.feedback.set({ kind: 'err', text: this.api.extractErrorMessage(err) });
    } finally {
      this.busy.set(false);
    }
  }

  async reject(id: string): Promise<void> {
    this.busy.set(true);
    this.feedback.set(null);
    try {
      await this.api.rejectHarvest(id, 'Rejeté après contrôle agronomique');
      this.feedback.set({
        kind: 'ok',
        text: 'Récolte rejetée et tracée dans harvest_db.',
      });
      this.refreshRequested.emit();
    } catch (err) {
      this.feedback.set({ kind: 'err', text: this.api.extractErrorMessage(err) });
    } finally {
      this.busy.set(false);
    }
  }
}
