import {
  AfterViewInit,
  Component,
  ElementRef,
  OnDestroy,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DecimalPipe } from '@angular/common';
import * as L from 'leaflet';
import { Farm, IrrigationMode, Parcel } from '../core/models';
import { OliveApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';

@Component({
  selector: 'app-parcel-map-tab',
  standalone: true,
  imports: [FormsModule, DecimalPipe],
  template: `
    <div class="stack-lg">
      <!-- Summary KPIs -->
      <div class="kpi-strip">
        <div class="kpi-card">
          <span class="kpi-label">Parcelles accessibles</span>
          <strong class="kpi-value mono">{{ parcels().length }}</strong>
          <span class="kpi-meta">{{ farms().length }} exploitations enregistrées</span>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">Surface totale</span>
          <strong class="kpi-value mono">{{ totalAreaHa() | number: '1.1-1' }} <small>ha</small></strong>
          <span class="kpi-meta">Couverture géométrique PostGIS</span>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">Inventaire arbres</span>
          <strong class="kpi-value mono">{{ totalTrees() | number: '1.0-0' }}</strong>
          <span class="kpi-meta">Densité moy. {{ avgDensity() | number: '1.0-0' }} arbres/ha</span>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">Variété dominante</span>
          <strong class="kpi-value">{{ dominantVariety() }}</strong>
          <span class="kpi-meta">Goutte-à-goutte : {{ dripCount() }} / {{ parcels().length }}</span>
        </div>
      </div>

      <div class="map-grid">
        <!-- Interactive Leaflet map -->
        <section class="panel map-panel">
          <div class="panel-header">
            <div>
              <h2 class="panel-title">Cartographie PostGIS des parcelles</h2>
              <p class="panel-subtitle">
                Polygones GeoJSON et centroïdes — cliquez sur une parcelle pour synchroniser les onglets.
              </p>
            </div>
            <div class="header-actions">
              <button type="button" class="btn btn-ghost btn-sm" (click)="fitAllBounds()">
                Recentrer
              </button>
              @if (auth.canCreateParcel()) {
                <button
                  type="button"
                  class="btn btn-primary btn-sm"
                  [disabled]="farms().length === 0"
                  (click)="openCreateModal()"
                >
                  + Nouvelle parcelle
                </button>
              }
            </div>
          </div>

          <div class="map-frame">
            <div #mapContainer class="leaflet-canvas" aria-label="Carte des parcelles oléicoles"></div>
            <div class="map-legend" aria-hidden="true">
              <span><i class="swatch swatch-default"></i> Parcelle</span>
              <span><i class="swatch swatch-selected"></i> Sélectionnée</span>
            </div>
          </div>

          @if (feedback()) {
            <div class="banner banner-ok" style="margin-top: 12px;">
              {{ feedback() }}
            </div>
          }
        </section>

        <!-- Right column: selected parcel details & list -->
        <div class="stack-md">
          <section class="panel">
            <div class="section-title-row">
              <h3 class="section-title" style="margin:0;">Fiche parcelle active</h3>
              @if (selectedParcel(); as sp) {
                <span class="pill pill-olive">{{ irrigationLabel(sp.irrigationMode) }}</span>
              }
            </div>

            @if (selectedParcel(); as p) {
              <div class="selected-name">{{ p.name }}</div>
              <div class="selected-sub">{{ p.farmName }} · {{ p.region }}</div>

              <dl class="detail-grid">
                <div>
                  <dt>Variété</dt>
                  <dd>{{ p.variety }}</dd>
                </div>
                <div>
                  <dt>Surface</dt>
                  <dd class="mono">{{ p.areaHa | number: '1.1-2' }} ha</dd>
                </div>
                <div>
                  <dt>Âge du verger</dt>
                  <dd class="mono">{{ p.ageYears }} ans</dd>
                </div>
                <div>
                  <dt>Arbres</dt>
                  <dd class="mono">{{ p.treeCount | number: '1.0-0' }}</dd>
                </div>
                <div>
                  <dt>Densité</dt>
                  <dd class="mono">{{ p.treeDensityPerHa | number: '1.0-0' }}/ha</dd>
                </div>
                <div>
                  <dt>Centroïde</dt>
                  <dd class="mono">{{ p.centroidLat | number: '1.3-3' }}, {{ p.centroidLon | number: '1.3-3' }}</dd>
                </div>
              </dl>
            } @else {
              <div class="empty-state">
                Sélectionnez une parcelle sur la carte ou dans la liste ci-dessous.
              </div>
            }
          </section>

          <section class="panel">
            <h3 class="section-title">Parcelles autorisées ({{ parcels().length }})</h3>
            <div class="parcel-list">
              @for (p of parcels(); track p.id) {
                <button
                  type="button"
                  class="parcel-item"
                  [class.parcel-item-active]="selectedParcel()?.id === p.id"
                  (click)="selectParcel.emit(p)"
                >
                  <div class="parcel-item-top">
                    <strong>{{ p.name }}</strong>
                    <span class="mono area-tag">{{ p.areaHa }} ha</span>
                  </div>
                  <div class="parcel-item-meta">
                    <span>{{ p.region }}</span>
                    <span>{{ p.variety }}</span>
                    <span>{{ irrigationLabel(p.irrigationMode) }}</span>
                  </div>
                </button>
              } @empty {
                <div class="empty-state">Aucune parcelle disponible pour ce compte.</div>
              }
            </div>
          </section>
        </div>
      </div>

      <!-- Create Parcel Modal -->
      @if (showCreateModal()) {
        <div class="modal-backdrop" (click)="closeCreateModal()" role="dialog" aria-modal="true" aria-labelledby="modal-parcel-title">
          <div class="modal-card" (click)="$event.stopPropagation()">
            <div class="modal-head">
              <div>
                <h3 id="modal-parcel-title">Créer une parcelle oléicole</h3>
                <p>Enregistrement PostGIS avec polygone GeoJSON (WGS84 / EPSG:4326).</p>
              </div>
              <button type="button" class="btn btn-ghost btn-sm" (click)="closeCreateModal()" aria-label="Fermer">✕</button>
            </div>

            <form (ngSubmit)="submitCreateParcel()" class="stack-md">
              <div class="form-2col">
                <div class="field span-2">
                  <label for="cp-farm">Exploitation propriétaire</label>
                  <select id="cp-farm" name="farmId" class="select" [(ngModel)]="form.farmId" required>
                    @for (f of farms(); track f.id) {
                      <option [value]="f.id">{{ f.name }} ({{ f.region }})</option>
                    }
                  </select>
                </div>

                <div class="field span-2">
                  <label for="cp-name">Nom de la parcelle</label>
                  <input id="cp-name" name="name" class="input" [(ngModel)]="form.name" required maxlength="120" placeholder="ex. Haouz Nord-Est" />
                </div>

                <div class="field">
                  <label for="cp-variety">Variété</label>
                  <select id="cp-variety" name="variety" class="select" [(ngModel)]="form.variety" required>
                    <option value="Picholine Marocaine">Picholine Marocaine</option>
                    <option value="Haouzia">Haouzia</option>
                    <option value="Menara">Menara</option>
                    <option value="Arbequina">Arbequina</option>
                    <option value="Arbosana">Arbosana</option>
                  </select>
                </div>

                <div class="field">
                  <label for="cp-irr">Mode d'irrigation</label>
                  <select id="cp-irr" name="irrigationMode" class="select" [(ngModel)]="form.irrigationMode" required>
                    <option value="DRIP">Goutte-à-goutte (DRIP)</option>
                    <option value="RAINFED">Pluvial / Bour (RAINFED)</option>
                    <option value="SURFACE">Gravitaire (SURFACE)</option>
                    <option value="MIXED">Mixte (MIXED)</option>
                  </select>
                </div>

                <div class="field">
                  <label for="cp-area">Surface (ha)</label>
                  <input id="cp-area" name="areaHa" type="number" step="0.1" min="0.1" class="input mono" [(ngModel)]="form.areaHa" required />
                </div>

                <div class="field">
                  <label for="cp-trees">Nombre d'arbres</label>
                  <input id="cp-trees" name="treeCount" type="number" min="1" class="input mono" [(ngModel)]="form.treeCount" required />
                </div>

                <div class="field">
                  <label for="cp-age">Âge moyen (ans)</label>
                  <input id="cp-age" name="ageYears" type="number" min="0" max="500" class="input mono" [(ngModel)]="form.ageYears" required />
                </div>

                <div class="field">
                  <span class="field-label">Densité estimée</span>
                  <div class="computed-readonly mono">
                    {{ previewDensity() | number: '1.0-0' }} arbres/ha
                  </div>
                </div>

                <div class="field">
                  <label for="cp-lat">Latitude centroïde</label>
                  <input id="cp-lat" name="lat" type="number" step="0.0001" class="input mono" [(ngModel)]="form.lat" required />
                </div>

                <div class="field">
                  <label for="cp-lon">Longitude centroïde</label>
                  <input id="cp-lon" name="lon" type="number" step="0.0001" class="input mono" [(ngModel)]="form.lon" required />
                </div>
              </div>

              @if (modalError()) {
                <div class="banner banner-error">{{ modalError() }}</div>
              }

              <div class="modal-actions">
                <button type="button" class="btn btn-ghost" (click)="closeCreateModal()">Annuler</button>
                <button type="submit" class="btn btn-primary" [disabled]="saving()">
                  @if (saving()) {
                    <span class="spinner"></span>
                    <span>Enregistrement…</span>
                  } @else {
                    <span>Créer la parcelle</span>
                  }
                </button>
              </div>
            </form>
          </div>
        </div>
      }
    </div>
  `,
  styles: [`
    .kpi-strip {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      gap: 14px;
    }

    .kpi-card {
      background: var(--surface);
      border: 1px solid var(--border);
      border-top: 3px solid var(--olive-800);
      border-radius: var(--radius-md);
      padding: 15px 18px;
      display: flex;
      flex-direction: column;
      gap: 4px;
      box-shadow: var(--shadow-sm);
    }

    .kpi-label {
      font-size: 11.5px;
      font-weight: 600;
      color: var(--ink-muted);
    }

    .kpi-value {
      font-size: 23px;
      font-weight: 700;
      color: var(--olive-900);
      letter-spacing: -0.02em;
      line-height: 1.2;
      font-variant-numeric: tabular-nums;
    }

    .kpi-value small {
      font-size: 13px;
      font-weight: 500;
      color: var(--ink-muted);
    }

    .kpi-meta {
      font-size: 11.5px;
      color: var(--ink-muted);
    }

    .map-grid {
      display: grid;
      grid-template-columns: minmax(0, 1.85fr) minmax(300px, 1fr);
      gap: 20px;
      align-items: start;
    }

    .header-actions {
      display: flex;
      gap: 8px;
      align-items: center;
    }

    .map-frame {
      position: relative;
      border-radius: var(--radius-md);
      overflow: hidden;
      border: 1px solid var(--border);
    }

    .leaflet-canvas {
      height: 450px;
      width: 100%;
    }

    .map-legend {
      position: absolute;
      bottom: 12px;
      left: 12px;
      z-index: 500;
      display: flex;
      gap: 12px;
      background: rgba(255, 255, 255, 0.94);
      border: 1px solid var(--border);
      border-radius: 999px;
      padding: 5px 12px;
      font-size: 11.5px;
      font-weight: 600;
      color: var(--ink-secondary);
      pointer-events: none;
    }

    .map-legend span {
      display: inline-flex;
      align-items: center;
      gap: 6px;
    }

    .swatch {
      width: 10px;
      height: 10px;
      border-radius: 3px;
      display: inline-block;
    }

    .swatch-default {
      background: var(--olive-700);
      border: 1.5px solid var(--olive-800);
    }

    .swatch-selected {
      background: var(--amber);
      border: 1.5px solid var(--terracotta-deep);
    }

    .section-title-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      margin-bottom: 12px;
    }

    .selected-name {
      font-size: 17px;
      font-weight: 700;
      color: var(--olive-900);
    }

    .selected-sub {
      font-size: 12.5px;
      color: var(--ink-muted);
      margin-top: 2px;
    }

    .detail-grid {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 12px;
      margin: 14px 0 0;
      padding-top: 14px;
      border-top: 1px solid var(--border);
    }

    .detail-grid dt {
      font-size: 11px;
      color: var(--ink-muted);
    }

    .detail-grid dd {
      margin: 2px 0 0;
      font-size: 13px;
      font-weight: 600;
      color: var(--ink);
    }

    .parcel-list {
      display: flex;
      flex-direction: column;
      gap: 7px;
      max-height: 290px;
      overflow-y: auto;
      padding-right: 2px;
    }

    .parcel-item {
      width: 100%;
      text-align: left;
      padding: 10px 12px;
      border-radius: var(--radius-sm);
      border: 1px solid var(--border);
      background: var(--bg);
      cursor: pointer;
      transition: border-color 0.14s ease, background-color 0.14s ease;
    }

    .parcel-item:hover {
      background: var(--sage-soft);
      border-color: var(--olive-700);
    }

    .parcel-item-active {
      background: var(--olive-800);
      border-color: var(--olive-800);
      color: #FFFFFF;
    }

    .parcel-item-active .parcel-item-meta,
    .parcel-item-active .area-tag {
      color: #D8E4DC;
    }

    .parcel-item-top {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
      font-size: 13px;
    }

    .area-tag {
      font-size: 11.5px;
      color: var(--ink-secondary);
      font-weight: 600;
    }

    .parcel-item-meta {
      display: flex;
      flex-wrap: wrap;
      gap: 6px 10px;
      font-size: 11.5px;
      color: var(--ink-muted);
      margin-top: 3px;
    }

    /* Modal */
    .modal-backdrop {
      position: fixed;
      inset: 0;
      z-index: 1200;
      background: rgba(30, 51, 36, 0.44);
      backdrop-filter: blur(3px);
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 20px;
    }

    .modal-card {
      width: 100%;
      max-width: 560px;
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-lg);
      padding: 22px 24px;
      box-shadow: var(--shadow-modal);
      max-height: 92vh;
      overflow-y: auto;
    }

    .modal-head {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
      margin-bottom: 18px;
    }

    .modal-head h3 {
      margin: 0;
      font-size: 18px;
      color: var(--olive-900);
    }

    .modal-head p {
      margin: 3px 0 0;
      font-size: 12.5px;
      color: var(--ink-muted);
    }

    .form-2col {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 12px;
    }

    .span-2 {
      grid-column: span 2;
    }

    .computed-readonly {
      padding: 8px 11px;
      border-radius: var(--radius-sm);
      border: 1px solid var(--border);
      background: var(--surface-alt);
      font-size: 13px;
      font-weight: 600;
      color: var(--olive-800);
    }

    .modal-actions {
      display: flex;
      justify-content: flex-end;
      gap: 8px;
      padding-top: 8px;
      border-top: 1px solid var(--border);
    }

    @media (max-width: 1024px) {
      .kpi-strip {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }

      .map-grid {
        grid-template-columns: 1fr;
      }
    }

    @media (max-width: 580px) {
      .kpi-strip,
      .form-2col {
        grid-template-columns: 1fr;
      }

      .span-2 {
        grid-column: span 1;
      }

      .leaflet-canvas {
        height: 360px;
      }
    }
  `],
})
export class ParcelMapTabComponent implements AfterViewInit, OnDestroy {
  readonly auth = inject(AuthService);
  private readonly api = inject(OliveApiService);

  readonly farms = input.required<Farm[]>();
  readonly parcels = input.required<Parcel[]>();
  readonly selectedParcel = input<Parcel | null>(null);

  readonly selectParcel = output<Parcel>();
  readonly refreshRequested = output<void>();

  readonly mapContainer = viewChild.required<ElementRef<HTMLDivElement>>('mapContainer');

  private map: L.Map | null = null;
  private layerGroup: L.LayerGroup | null = null;
  private lastBounds: L.LatLngBounds | null = null;

  readonly showCreateModal = signal(false);
  readonly saving = signal(false);
  readonly modalError = signal<string | null>(null);
  readonly feedback = signal<string | null>(null);

  form = {
    farmId: '',
    name: '',
    variety: 'Picholine Marocaine',
    irrigationMode: 'DRIP' as IrrigationMode,
    areaHa: 12,
    treeCount: 2400,
    ageYears: 14,
    lat: 31.63,
    lon: -8.0,
  };

  readonly totalAreaHa = computed(() =>
    this.parcels().reduce((acc, p) => acc + (p.areaHa || 0), 0)
  );
  readonly totalTrees = computed(() =>
    this.parcels().reduce((acc, p) => acc + (p.treeCount || 0), 0)
  );
  readonly avgDensity = computed(() => {
    const area = this.totalAreaHa();
    return area > 0 ? this.totalTrees() / area : 0;
  });
  readonly dripCount = computed(() =>
    this.parcels().filter((p) => p.irrigationMode === 'DRIP').length
  );
  readonly dominantVariety = computed(() => {
    const counts = new Map<string, number>();
    for (const p of this.parcels()) {
      counts.set(p.variety, (counts.get(p.variety) ?? 0) + 1);
    }
    let best = '—';
    let max = 0;
    for (const [k, v] of counts.entries()) {
      if (v > max) {
        max = v;
        best = k;
      }
    }
    return best;
  });

  constructor() {
    effect(() => {
      const parcels = this.parcels();
      const selectedId = this.selectedParcel()?.id ?? null;
      this.renderLayers(parcels, selectedId);
    });
  }

  ngAfterViewInit(): void {
    const map = L.map(this.mapContainer().nativeElement, {
      center: [32.3, -6.8],
      zoom: 6,
      scrollWheelZoom: true,
    });

    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '&copy; OpenStreetMap · OliveSmart OLV-5',
      maxZoom: 18,
    }).addTo(map);

    this.layerGroup = L.layerGroup().addTo(map);
    this.map = map;

    this.renderLayers(this.parcels(), this.selectedParcel()?.id ?? null);
    setTimeout(() => map.invalidateSize(), 120);
  }

  ngOnDestroy(): void {
    this.map?.remove();
    this.map = null;
    this.layerGroup = null;
  }

  irrigationLabel(mode: IrrigationMode): string {
    switch (mode) {
      case 'DRIP':
        return 'Goutte-à-goutte';
      case 'RAINFED':
        return 'Pluvial (bour)';
      case 'SURFACE':
        return 'Gravitaire';
      case 'MIXED':
        return 'Mixte';
      default:
        return mode;
    }
  }

  previewDensity(): number {
    return this.form.areaHa > 0 ? this.form.treeCount / this.form.areaHa : 0;
  }

  fitAllBounds(): void {
    if (this.map && this.lastBounds && this.lastBounds.isValid()) {
      this.map.fitBounds(this.lastBounds, { padding: [36, 36], maxZoom: 12 });
    }
  }

  openCreateModal(): void {
    this.form = {
      farmId: this.farms()[0]?.id ?? '',
      name: '',
      variety: 'Picholine Marocaine',
      irrigationMode: 'DRIP',
      areaHa: 12,
      treeCount: 2400,
      ageYears: 14,
      lat: this.selectedParcel()?.centroidLat ? Number((this.selectedParcel()!.centroidLat + 0.02).toFixed(4)) : 31.63,
      lon: this.selectedParcel()?.centroidLon ? Number((this.selectedParcel()!.centroidLon + 0.02).toFixed(4)) : -8.0,
    };
    this.modalError.set(null);
    this.showCreateModal.set(true);
  }

  closeCreateModal(): void {
    this.showCreateModal.set(false);
  }

  async submitCreateParcel(): Promise<void> {
    if (!this.form.farmId || !this.form.name.trim()) {
      this.modalError.set('Exploitation et nom de parcelle obligatoires.');
      return;
    }
    this.saving.set(true);
    this.modalError.set(null);
    try {
      // Build a small valid closed square GeoJSON polygon around centroid scaled to areaHa
      const halfKm = Math.max(0.15, Math.sqrt(this.form.areaHa / 100) / 2);
      const dLat = halfKm / 111.32;
      const dLon = halfKm / (111.32 * Math.max(0.3, Math.cos((this.form.lat * Math.PI) / 180)));
      const minLat = Number((this.form.lat - dLat).toFixed(6));
      const maxLat = Number((this.form.lat + dLat).toFixed(6));
      const minLon = Number((this.form.lon - dLon).toFixed(6));
      const maxLon = Number((this.form.lon + dLon).toFixed(6));

      const created = await this.api.createParcel({
        farmId: this.form.farmId,
        name: this.form.name.trim(),
        areaHa: Number(this.form.areaHa),
        variety: this.form.variety,
        ageYears: Number(this.form.ageYears),
        irrigationMode: this.form.irrigationMode,
        treeCount: Number(this.form.treeCount),
        geometry: {
          type: 'Polygon',
          coordinates: [
            [
              [minLon, minLat],
              [maxLon, minLat],
              [maxLon, maxLat],
              [minLon, maxLat],
              [minLon, minLat],
            ],
          ],
        },
      });

      this.showCreateModal.set(false);
      this.feedback.set(`Parcelle « ${created.name} » créée dans PostGIS (${created.areaHa} ha).`);
      this.selectParcel.emit(created);
      this.refreshRequested.emit();
    } catch (err) {
      this.modalError.set(this.api.extractErrorMessage(err));
    } finally {
      this.saving.set(false);
    }
  }

  private renderLayers(parcels: Parcel[], selectedId: string | null): void {
    const map = this.map;
    const group = this.layerGroup;
    if (!map || !group) return;

    group.clearLayers();
    const boundsPoints: L.LatLngExpression[] = [];

    for (const parcel of parcels) {
      const isSelected = parcel.id === selectedId;
      const stroke = isSelected ? '#A85527' : '#2D4A36';
      const fill = isSelected ? '#D98A2B' : '#3E6349';

      const popupHtml = `
        <div style="min-width:190px;">
          <div style="font-weight:700;color:#2D4A36;font-size:13px;">${this.escapeHtml(parcel.name)}</div>
          <div style="color:#647067;font-size:11.5px;margin-bottom:6px;">${this.escapeHtml(parcel.farmName)} · ${this.escapeHtml(parcel.region)}</div>
          <div style="font-size:12px;">
            <div>Variété : <strong>${this.escapeHtml(parcel.variety)}</strong></div>
            <div>Irrigation : <strong>${this.escapeHtml(this.irrigationLabel(parcel.irrigationMode))}</strong></div>
            <div>Surface : <strong>${parcel.areaHa} ha</strong> · <strong>${parcel.treeCount.toLocaleString('fr-FR')}</strong> arbres (${parcel.treeDensityPerHa}/ha)</div>
          </div>
        </div>
      `;

      if (parcel.geometry?.coordinates?.[0]?.length) {
        const latLngs: [number, number][] = parcel.geometry.coordinates[0].map(
          ([lon, lat]) => [lat, lon]
        );
        boundsPoints.push(...latLngs);

        const poly = L.polygon(latLngs, {
          color: stroke,
          fillColor: fill,
          fillOpacity: isSelected ? 0.5 : 0.32,
          weight: isSelected ? 3 : 2,
        });
        poly.bindPopup(popupHtml);
        poly.on('click', () => this.selectParcel.emit(parcel));
        poly.addTo(group);
      }

      if (Number.isFinite(parcel.centroidLat) && Number.isFinite(parcel.centroidLon)) {
        const pt: [number, number] = [parcel.centroidLat, parcel.centroidLon];
        boundsPoints.push(pt);
        L.circleMarker(pt, {
          radius: isSelected ? 7 : 5,
          color: '#FFFFFF',
          weight: 2,
          fillColor: stroke,
          fillOpacity: 1,
        })
          .bindPopup(popupHtml)
          .on('click', () => this.selectParcel.emit(parcel))
          .addTo(group);
      }
    }

    if (boundsPoints.length > 0) {
      const bounds = L.latLngBounds(boundsPoints);
      const isFirstLoad = this.lastBounds === null;
      this.lastBounds = bounds;
      if (isFirstLoad) {
        map.fitBounds(bounds, { padding: [36, 36], maxZoom: 12 });
      }
    }
  }

  private escapeHtml(value: string): string {
    return value
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }
}
