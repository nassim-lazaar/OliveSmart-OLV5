import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { AppComponent } from './app.component';
import { AuthService } from './core/auth.service';
import { OliveApiService } from './core/api.service';
import { Parcel, UserRole } from './core/models';

const sampleParcel: Parcel = {
  id: 'p-1',
  farmId: 'f-1',
  farmName: 'Ferme Atlas',
  region: 'Marrakech-Safi',
  ownerId: 'u-1',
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

describe('AppComponent', () => {
  let fixture: ComponentFixture<AppComponent>;
  let component: AppComponent;
  const isAuthenticated = signal(false);
  const roles = signal<UserRole[]>([]);
  const username = signal('agronomist1');
  let authMock: Record<string, unknown>;
  let apiMock: Record<string, jest.Mock>;

  beforeEach(async () => {
    isAuthenticated.set(false);
    roles.set(['AGRONOMIST']);

    authMock = {
      isAuthenticated: isAuthenticated.asReadonly(),
      roles: roles.asReadonly(),
      username: username.asReadonly(),
      session: signal(null).asReadonly(),
      canValidateHarvest: signal(true).asReadonly(),
      canRequestForecast: signal(true).asReadonly(),
      canGenerateScenarios: signal(true).asReadonly(),
      canTrainModel: signal(false).asReadonly(),
      canCreateParcel: signal(true).asReadonly(),
      logout: jest.fn(() => isAuthenticated.set(false)),
    };

    apiMock = {
      getFarms: jest.fn().mockResolvedValue([]),
      getParcels: jest.fn().mockResolvedValue([sampleParcel]),
      getHarvests: jest.fn().mockResolvedValue([]),
      getForecasts: jest.fn().mockResolvedValue([]),
      getNotifications: jest.fn().mockResolvedValue([
        {
          id: 'n-1',
          userId: 'u-1',
          parcelId: 'p-1',
          type: 'FORECAST_READY',
          message: 'Ready',
          status: 'UNREAD',
          createdAt: '2026-11-01T00:00:00Z',
        },
      ]),
      getExperimentsSummary: jest.fn().mockResolvedValue(null),
      getCampaignPlan: jest.fn().mockResolvedValue({
        campaign: 2026,
        scenarios: [],
        regionalBiasPct: {},
      }),
      extractErrorMessage: jest.fn(() => 'err'),
    };

    await TestBed.configureTestingModule({
      imports: [AppComponent],
      providers: [
        { provide: AuthService, useValue: authMock },
        { provide: OliveApiService, useValue: apiMock },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(AppComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('shows login view when unauthenticated and computes role labels', () => {
    expect(fixture.nativeElement.querySelector('app-login-view')).not.toBeNull();
    expect(component.rolesLabel()).toBe('AGRONOMIST');
    roles.set([]);
    expect(component.rolesLabel()).toBe('USER');
  });

  it('refreshes all data on authentication and handles partial failures', async () => {
    isAuthenticated.set(true);
    await component.refreshAll();
    expect(component.parcels()).toEqual([sampleParcel]);
    expect(component.selectedParcel()).toEqual(sampleParcel);
    expect(component.unreadCount()).toBe(1);
    expect(component.loadWarning()).toBeNull();

    component.onNotificationMarkedRead('n-1');
    expect(component.unreadCount()).toBe(0);

    apiMock['getFarms'].mockRejectedValue(new Error('down'));
    apiMock['getHarvests'].mockRejectedValue(new Error('down'));
    apiMock['getCampaignPlan'].mockRejectedValue(new Error('down'));
    await component.refreshAll();
    expect(component.loadWarning()).toContain('exploitations');
    expect(component.loadWarning()).toContain('récoltes');
    expect(component.campaignPlan()).toBeNull();
  });

  it('switches campaign and resets state on logout', () => {
    component.onAuthenticated();
    expect(component.activeTab()).toBe('map');

    component.onCampaignChange(2027);
    expect(component.planCampaign()).toBe(2027);
    expect(apiMock['getCampaignPlan']).toHaveBeenCalledWith(2027);

    component.logout();
    expect(authMock['logout']).toHaveBeenCalled();
    expect(component.parcels()).toEqual([]);
    expect(component.selectedParcel()).toBeNull();
    expect(component.notifications()).toEqual([]);
  });
});
