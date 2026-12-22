import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { PlanningTabComponent } from './planning-tab.component';
import { AuthService } from '../core/auth.service';
import { OliveApiService } from '../core/api.service';
import { CampaignPlan, Forecast, Parcel } from '../core/models';

const sampleParcel: Parcel = {
  id: 'p-1',
  farmId: 'f-1',
  farmName: 'Ferme Atlas',
  region: 'Marrakech-Safi',
  ownerId: 'u-1',
  name: 'Parcelle Sud',
  areaHa: 10,
  geometry: null,
  centroidLat: 31.6,
  centroidLon: -8.0,
  variety: 'Menara',
  ageYears: 10,
  irrigationMode: 'DRIP',
  treeCount: 2000,
  treeDensityPerHa: 200,
};

const sampleForecast: Forecast = {
  requestId: 'req-1',
  forecastId: 'fc-1',
  parcelId: 'p-1',
  campaign: 2026,
  forecastDate: '2026-08-15',
  featureSetId: 'fs-1',
  datasetVersion: 'v1',
  modelVersion: 'xgb-1',
  status: 'COMPLETED',
  estimateKgHa: 4000,
  lowerKgHa: 3500,
  upperKgHa: 4500,
  confidence: 0.9,
  resultUri: null,
  durationMs: 100,
  disclaimer: '',
  errorCode: null,
  createdAt: '2026-08-15T00:00:00Z',
  explanations: [],
};

const samplePlan: CampaignPlan = {
  campaign: 2026,
  regionalBiasPct: { 'Marrakech-Safi': 18.2, 'Fes-Meknes': -4.5 },
  scenarios: [
    {
      id: 's-1',
      campaign: 2026,
      type: 'PRUDENT',
      totalKg: 35000,
      laborNeeds: 12,
      logistics: '2 camions',
      plans: [],
    },
    {
      id: 's-2',
      campaign: 2026,
      type: 'MEDIAN',
      totalKg: 40000,
      laborNeeds: 15,
      logistics: '3 camions',
      plans: [
        {
          id: 'item-1',
          parcelId: 'p-1',
          region: 'Marrakech-Safi',
          areaHa: 10,
          plannedDate: '2026-11-15',
          expectedKg: 40000,
          actualKg: 47200,
          gapPct: 18.0,
        },
        {
          id: 'item-2',
          parcelId: 'unknown-99999',
          region: 'Fes-Meknes',
          areaHa: 8,
          plannedDate: '2026-11-20',
          expectedKg: 20000,
          actualKg: 21000,
          gapPct: 5.0,
        },
      ],
    },
    {
      id: 's-3',
      campaign: 2026,
      type: 'OPTIMISTIC',
      totalKg: 45000,
      laborNeeds: 18,
      logistics: '4 camions',
      plans: [],
    },
  ],
};

describe('PlanningTabComponent', () => {
  let fixture: ComponentFixture<PlanningTabComponent>;
  let component: PlanningTabComponent;
  let apiMock: { generateScenarios: jest.Mock; extractErrorMessage: jest.Mock };
  const canGenerateScenarios = signal(true);

  beforeEach(async () => {
    apiMock = {
      generateScenarios: jest.fn(),
      extractErrorMessage: jest.fn(() => 'Scenario error'),
    };

    await TestBed.configureTestingModule({
      imports: [PlanningTabComponent],
      providers: [
        { provide: AuthService, useValue: { canGenerateScenarios: canGenerateScenarios.asReadonly() } },
        { provide: OliveApiService, useValue: apiMock },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(PlanningTabComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('parcels', [sampleParcel]);
    fixture.componentRef.setInput('forecasts', [sampleForecast]);
    fixture.componentRef.setInput('campaignPlan', samplePlan);
    fixture.componentRef.setInput('campaign', 2026);
    fixture.detectChanges();
  });

  it('renders all three scenario cards and highlights the MEDIAN scenario', () => {
    const cards = fixture.nativeElement.querySelectorAll('.scenario-card');
    expect(cards.length).toBe(3);
    expect(fixture.nativeElement.querySelectorAll('.scenario-median').length).toBe(1);
    expect(cards[1].textContent).toContain('MEDIAN');
    expect(cards[1].textContent).toContain('15 ouvriers');
  });

  it('highlights gap pills and regional bias chips exceeding 15%', () => {
    const alertChips = fixture.nativeElement.querySelectorAll('.bias-chip.bias-alert');
    expect(alertChips.length).toBe(1);
    expect(alertChips[0].textContent).toContain('Marrakech-Safi');

    const dangerPills = fixture.nativeElement.querySelectorAll('table .pill-danger');
    const okPills = fixture.nativeElement.querySelectorAll('table .pill-ok');
    expect(dangerPills.length).toBe(1);
    expect(okPills.length).toBe(1);
  });

  it('emits campaignChanged only for valid years between 2000 and 2100', () => {
    const emitted: number[] = [];
    component.campaignChanged.subscribe((y) => emitted.push(y));

    component.onCampaignInput(1999);
    component.onCampaignInput(2027.9);
    component.onCampaignInput(2101);
    expect(emitted).toEqual([2027]);
  });

  it('generates scenarios using matching completed forecast data and emits refresh', async () => {
    apiMock.generateScenarios.mockResolvedValue(samplePlan.scenarios);
    const refreshed: number[] = [];
    component.planRefreshRequested.subscribe((c) => refreshed.push(c));

    await component.generateScenarios();
    expect(apiMock.generateScenarios).toHaveBeenCalledWith({
      campaign: 2026,
      parcels: [
        {
          parcelId: 'p-1',
          region: 'Marrakech-Safi',
          areaHa: 10,
          estimateKgHa: 4000,
          lowerKgHa: 3500,
          upperKgHa: 4500,
          plannedDate: '2026-11-15',
        },
      ],
    });
    expect(refreshed).toEqual([2026]);
    expect(component.feedback()?.kind).toBe('ok');
  });
});
