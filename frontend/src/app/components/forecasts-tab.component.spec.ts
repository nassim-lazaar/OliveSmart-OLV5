import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { ForecastsTabComponent } from './forecasts-tab.component';
import { AuthService } from '../core/auth.service';
import { OliveApiService } from '../core/api.service';
import { Forecast, Parcel } from '../core/models';

const sampleParcel: Parcel = {
  id: 'parcel-123456',
  farmId: 'farm-1',
  farmName: 'Ferme Atlas',
  region: 'Marrakech-Safi',
  ownerId: 'owner-1',
  name: 'Olivier Haouz',
  areaHa: 12,
  geometry: null,
  centroidLat: 31.6,
  centroidLon: -8.0,
  variety: 'Picholine',
  ageYears: 14,
  irrigationMode: 'DRIP',
  treeCount: 2400,
  treeDensityPerHa: 200,
};

const sampleForecast: Forecast = {
  requestId: 'req-001',
  forecastId: 'fc-001',
  parcelId: sampleParcel.id,
  campaign: 2026,
  forecastDate: '2026-08-15',
  featureSetId: 'fs-1',
  datasetVersion: 'v1',
  modelVersion: 'xgb-1.0',
  status: 'COMPLETED',
  estimateKgHa: 4000,
  lowerKgHa: 3200,
  upperKgHa: 4800,
  confidence: 0.9,
  resultUri: null,
  durationMs: 120,
  disclaimer: 'Estimation statistique non garantie.',
  errorCode: null,
  createdAt: '2026-08-15T10:00:00Z',
  explanations: [
    { featureName: 'rain_spring', shapValue: 120.5 },
    { featureName: 'heat_wave_days', shapValue: -410.2 },
    { featureName: 'ndvi_peak', shapValue: 260.0 },
  ],
};

describe('ForecastsTabComponent', () => {
  let fixture: ComponentFixture<ForecastsTabComponent>;
  let component: ForecastsTabComponent;
  let apiMock: {
    requestForecast: jest.Mock;
    getForecastById: jest.Mock;
    extractErrorMessage: jest.Mock;
  };
  const canRequestForecast = signal(true);

  beforeEach(async () => {
    apiMock = {
      requestForecast: jest.fn(),
      getForecastById: jest.fn(),
      extractErrorMessage: jest.fn(() => 'API error'),
    };

    await TestBed.configureTestingModule({
      imports: [ForecastsTabComponent],
      providers: [
        { provide: AuthService, useValue: { canRequestForecast: canRequestForecast.asReadonly() } },
        { provide: OliveApiService, useValue: apiMock },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ForecastsTabComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('parcels', [sampleParcel]);
    fixture.componentRef.setInput('forecasts', [sampleForecast]);
    fixture.detectChanges();
  });

  it('updates forecastDate on horizon quick-select buttons (6m / 3m / 1m)', () => {
    component.campaign = 2026;
    component.applyHorizon(6);
    expect(component.forecastDate).toBe('2026-05-15');

    component.applyHorizon(3);
    expect(component.forecastDate).toBe('2026-08-15');

    component.applyHorizon(1);
    expect(component.forecastDate).toBe('2026-10-15');
  });

  it('computes conformal interval bar metrics accurately', () => {
    const metrics = component.intervalMetrics();
    expect(metrics.width).toBe(1600);
    expect(metrics.scaleMin).toBeLessThanOrEqual(3200);
    expect(metrics.scaleMax).toBeGreaterThanOrEqual(4800);
    expect(metrics.bandLeftPct).toBeGreaterThanOrEqual(0);
    expect(metrics.bandWidthPct).toBeGreaterThan(0);
    expect(metrics.bandWidthPct).toBeLessThanOrEqual(100);
    expect(metrics.estPct).toBeGreaterThan(metrics.bandLeftPct);
    expect(metrics.estPct).toBeLessThan(metrics.bandLeftPct + metrics.bandWidthPct);
  });

  it('sorts SHAP explanations by descending absolute impact and scales bars', () => {
    const sorted = component.sortedExplanations();
    expect(sorted.map((s) => s.featureName)).toEqual([
      'heat_wave_days',
      'ndvi_peak',
      'rain_spring',
    ]);
    expect(component.shapHalfPct(-410.2)).toBe(48);
    expect(component.shapHalfPct(120.5)).toBeGreaterThanOrEqual(2);
    expect(component.shapHalfPct(120.5)).toBeLessThan(48);
  });

  it('resolves parcel names and emits selectParcel on parcel change', () => {
    const selected: Parcel[] = [];
    component.selectParcel.subscribe((p) => selected.push(p));

    expect(component.parcelName(sampleParcel.id)).toBe('Olivier Haouz');
    expect(component.parcelName('unknown-id-999')).toBe('unknown-');

    component.onParcelChange(sampleParcel.id);
    expect(selected).toEqual([sampleParcel]);
  });

  it('requests a forecast and polls until COMPLETED', async () => {
    jest.useFakeTimers();
    apiMock.requestForecast.mockResolvedValue({ requestId: 'req-new', status: 'PENDING' });
    apiMock.getForecastById.mockResolvedValue({
      ...sampleForecast,
      requestId: 'req-new',
      status: 'COMPLETED',
      estimateKgHa: 3950,
    });

    const refreshed: number[] = [];
    component.refreshRequested.subscribe(() => refreshed.push(1));

    const promise = component.requestForecast();
    await jest.advanceTimersByTimeAsync(1500);
    await promise;
    jest.useRealTimers();

    expect(apiMock.requestForecast).toHaveBeenCalled();
    expect(component.statusMsg()).toContain('3950.0 kg/ha');
    expect(refreshed.length).toBe(2);
    expect(component.busy()).toBe(false);
  });

  it('handles forecast request errors cleanly', async () => {
    apiMock.requestForecast.mockRejectedValue(new Error('boom'));
    await component.requestForecast();
    expect(component.errorMsg()).toBe('API error');
    expect(component.statusMsg()).toBeNull();
    expect(component.busy()).toBe(false);
  });

  it('renders data provenance badges (LIVE / FALLBACK / PROXY) for external sources', () => {
    fixture.componentRef.setInput('forecasts', [
      {
        ...sampleForecast,
        sourceProvenance: {
          NASA_POWER: 'LIVE',
          SENTINEL2: 'LIVE',
          WAPOR: 'FALLBACK',
        },
      },
    ]);
    fixture.detectChanges();

    const badges = Array.from(
      fixture.nativeElement.querySelectorAll('.prov-badge')
    ) as HTMLElement[];
    expect(badges.length).toBe(3);
    expect(badges[0].textContent).toContain('NASA POWER');
    expect(badges[0].textContent).toContain('LIVE');
    expect(badges[0].classList.contains('prov-live')).toBe(true);
    expect(badges[1].textContent).toContain('Sentinel-2');
    expect(badges[1].classList.contains('prov-live')).toBe(true);
    expect(badges[2].textContent).toContain('WaPOR v3');
    expect(badges[2].textContent).toContain('FALLBACK');
    expect(badges[2].classList.contains('prov-fallback')).toBe(true);
  });
});
