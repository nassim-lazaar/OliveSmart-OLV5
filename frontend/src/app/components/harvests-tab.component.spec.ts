import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { HarvestsTabComponent } from './harvests-tab.component';
import { AuthService } from '../core/auth.service';
import { OliveApiService } from '../core/api.service';
import { Harvest, Parcel } from '../core/models';

const sampleParcel: Parcel = {
  id: 'p-1',
  farmId: 'f-1',
  farmName: 'Ferme Atlas',
  region: 'Marrakech-Safi',
  ownerId: 'u-1',
  name: 'Olivier Nord',
  areaHa: 10,
  geometry: null,
  centroidLat: 31.6,
  centroidLon: -8.0,
  variety: 'Picholine',
  ageYears: 12,
  irrigationMode: 'DRIP',
  treeCount: 2000,
  treeDensityPerHa: 200,
};

const sampleHarvests: Harvest[] = [
  {
    id: 'h-1',
    parcelId: 'p-1',
    campaign: 2026,
    harvestDate: '2026-11-15',
    quantityKg: 45000,
    areaHa: 10,
    yieldKgHa: 4500,
    status: 'DECLARED',
    declaredBy: 'farmer1',
    validatedAt: null,
    rejectionReason: null,
  },
  {
    id: 'h-2',
    parcelId: 'p-1',
    campaign: 2025,
    harvestDate: '2025-11-10',
    quantityKg: 38000,
    areaHa: 10,
    yieldKgHa: 3800,
    status: 'VALIDATED',
    declaredBy: 'farmer1',
    validatedAt: '2025-11-12T00:00:00Z',
    rejectionReason: null,
  },
];

describe('HarvestsTabComponent', () => {
  let fixture: ComponentFixture<HarvestsTabComponent>;
  let component: HarvestsTabComponent;
  let apiMock: {
    declareHarvest: jest.Mock;
    validateHarvest: jest.Mock;
    rejectHarvest: jest.Mock;
    extractErrorMessage: jest.Mock;
  };
  const canValidateHarvest = signal(true);

  beforeEach(async () => {
    apiMock = {
      declareHarvest: jest.fn(),
      validateHarvest: jest.fn(),
      rejectHarvest: jest.fn(),
      extractErrorMessage: jest.fn(() => 'Harvest error'),
    };

    await TestBed.configureTestingModule({
      imports: [HarvestsTabComponent],
      providers: [
        { provide: AuthService, useValue: { canValidateHarvest: canValidateHarvest.asReadonly() } },
        { provide: OliveApiService, useValue: apiMock },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(HarvestsTabComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('parcels', [sampleParcel]);
    fixture.componentRef.setInput('harvests', sampleHarvests);
    fixture.detectChanges();
  });

  it('computes yield plausibility preview and flags out-of-range values', () => {
    component.quantityKg.set(45000);
    expect(component.previewYieldKgHa()).toBe(4500);
    expect(component.isYieldPlausible()).toBe(true);

    component.quantityKg.set(500); // 50 kg/ha < 100
    expect(component.previewYieldKgHa()).toBe(50);
    expect(component.isYieldPlausible()).toBe(false);

    component.quantityKg.set(300000); // 30000 kg/ha > 25000
    expect(component.previewYieldKgHa()).toBe(30000);
    expect(component.isYieldPlausible()).toBe(false);

    component.quantityKg.set(0);
    expect(component.previewYieldKgHa()).toBeNull();
    expect(component.isYieldPlausible()).toBe(true);
  });

  it('counts harvests by status accurately', () => {
    expect(component.countByStatus('DECLARED')).toBe(1);
    expect(component.countByStatus('VALIDATED')).toBe(1);
    expect(component.countByStatus('REJECTED')).toBe(0);
  });

  it('declares, validates, and rejects harvests and emits refreshRequested', async () => {
    const refreshed: number[] = [];
    component.refreshRequested.subscribe(() => refreshed.push(1));

    apiMock.declareHarvest.mockResolvedValue({ ...sampleHarvests[0], yieldKgHa: 4500 });
    await component.declare();
    expect(apiMock.declareHarvest).toHaveBeenCalled();
    expect(component.feedback()?.kind).toBe('ok');

    apiMock.validateHarvest.mockResolvedValue({ ...sampleHarvests[0], status: 'VALIDATED' });
    await component.validate('h-1');
    expect(apiMock.validateHarvest).toHaveBeenCalledWith('h-1');

    apiMock.rejectHarvest.mockResolvedValue({ ...sampleHarvests[0], status: 'REJECTED' });
    await component.reject('h-1');
    expect(apiMock.rejectHarvest).toHaveBeenCalledWith('h-1', 'Rejeté après contrôle agronomique');
    expect(refreshed.length).toBe(3);
  });

  it('shows error feedback when declaring a harvest fails', async () => {
    apiMock.declareHarvest.mockRejectedValue(new Error('400'));
    await component.declare();
    expect(component.feedback()).toEqual({ kind: 'err', text: 'Harvest error' });
  });
});
