import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { OliveApiService } from './api.service';
import { environment } from '../../environments/environment';

describe('OliveApiService', () => {
  let service: OliveApiService;
  let httpMock: HttpTestingController;
  const base = environment.apiGatewayUrl;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(OliveApiService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('extracts clear error messages from HttpErrorResponse, Error, and unknown values', () => {
    expect(service.extractErrorMessage(new HttpErrorResponse({ status: 0 }))).toContain(
      'Passerelle API inaccessible'
    );
    expect(
      service.extractErrorMessage(
        new HttpErrorResponse({ status: 400, error: { message: 'Champ invalide' } })
      )
    ).toBe('Champ invalide');
    expect(
      service.extractErrorMessage(
        new HttpErrorResponse({ status: 422, error: { error: 'Unprocessable' } })
      )
    ).toBe('Unprocessable');
    expect(
      service.extractErrorMessage(
        new HttpErrorResponse({ status: 403, error: { detail: 'Accès refusé' } })
      )
    ).toBe('Accès refusé');
    expect(
      service.extractErrorMessage(new HttpErrorResponse({ status: 500, error: 'Boom' }))
    ).toBe('Boom');
    expect(
      service.extractErrorMessage(
        new HttpErrorResponse({ status: 502, statusText: 'Bad Gateway', error: null })
      )
    ).toBe('Erreur API (502) : Bad Gateway');
    expect(
      service.extractErrorMessage(new HttpErrorResponse({ status: 404, error: {} }))
    ).toBe('Erreur API (404) : Unknown Error');
    expect(service.extractErrorMessage(new Error('Network down'))).toBe('Network down');
    expect(service.extractErrorMessage('oops')).toContain('Erreur inattendue');
  });

  it('calls farms and parcels endpoints', async () => {
    const farmsP = service.getFarms();
    const farmsReq = httpMock.expectOne(`${base}/api/farms`);
    expect(farmsReq.request.method).toBe('GET');
    farmsReq.flush([{ id: 'f1', name: 'Ferme Atlas', region: 'Marrakech-Safi', ownerId: 'u1' }]);
    expect((await farmsP).length).toBe(1);

    const createFarmP = service.createFarm({ name: 'Ferme Rif', region: 'Tanger' });
    const cfReq = httpMock.expectOne(`${base}/api/farms`);
    expect(cfReq.request.method).toBe('POST');
    cfReq.flush({ id: 'f2', name: 'Ferme Rif', region: 'Tanger', ownerId: 'u1' });
    expect((await createFarmP).id).toBe('f2');

    const parcelsP = service.getParcels();
    const pReq = httpMock.expectOne(`${base}/api/parcels`);
    expect(pReq.request.method).toBe('GET');
    pReq.flush([]);
    expect(await parcelsP).toEqual([]);

    const createParcelP = service.createParcel({
      farmId: 'f1',
      name: 'P1',
      areaHa: 10,
      geometry: { type: 'Polygon', coordinates: [] },
      variety: 'Picholine',
      ageYears: 12,
      irrigationMode: 'DRIP',
      treeCount: 1500,
    });
    const cpReq = httpMock.expectOne(`${base}/api/parcels`);
    expect(cpReq.request.method).toBe('POST');
    cpReq.flush({ id: 'p1' });
    expect((await createParcelP).id).toBe('p1');
  });

  it('calls harvest endpoints including URL-encoded reject reason filter', async () => {
    const getP = service.getHarvests();
    httpMock.expectOne(`${base}/api/harvests`).flush([]);
    expect(await getP).toEqual([]);

    const declP = service.declareHarvest({
      parcelId: 'p1',
      campaign: 2026,
      harvestDate: '2026-11-18',
      quantityKg: 5000,
    });
    const declReq = httpMock.expectOne(`${base}/api/harvests`);
    expect(declReq.request.method).toBe('POST');
    declReq.flush({ id: 'h1', status: 'DECLARED' });
    expect((await declP).id).toBe('h1');

    const valP = service.validateHarvest('h1');
    const valReq = httpMock.expectOne(`${base}/api/harvests/h1/validate`);
    expect(valReq.request.method).toBe('PUT');
    valReq.flush({ id: 'h1', status: 'VALIDATED' });
    expect((await valP).status).toBe('VALIDATED');

    const rejWithReasonP = service.rejectHarvest('h1', 'Valeur hors norme');
    const rejReq = httpMock.expectOne(
      `${base}/api/harvests/h1/reject?reason=${encodeURIComponent('Valeur hors norme')}`
    );
    expect(rejReq.request.method).toBe('PUT');
    rejReq.flush({ id: 'h1', status: 'REJECTED' });
    expect((await rejWithReasonP).status).toBe('REJECTED');

    const rejNoReasonP = service.rejectHarvest('h2', '   ');
    const rejReq2 = httpMock.expectOne(`${base}/api/harvests/h2/reject`);
    expect(rejReq2.request.method).toBe('PUT');
    rejReq2.flush({ id: 'h2', status: 'REJECTED' });
    expect((await rejNoReasonP).status).toBe('REJECTED');
  });

  it('calls forecasts, planning, ML Lab, and notifications endpoints', async () => {
    const fcListP = service.getForecasts();
    httpMock.expectOne(`${base}/api/yield-forecasts`).flush([]);
    await fcListP;

    const fcByIdP = service.getForecastById('req-1');
    httpMock.expectOne(`${base}/api/yield-forecasts/req-1`).flush({ requestId: 'req-1' });
    expect((await fcByIdP).requestId).toBe('req-1');

    const fcReqP = service.requestForecast({
      parcelId: 'p1',
      campaign: 2026,
      forecastDate: '2026-08-15',
    });
    const fcPost = httpMock.expectOne(`${base}/api/yield-forecasts`);
    expect(fcPost.request.method).toBe('POST');
    fcPost.flush({ requestId: 'req-2', status: 'PENDING' });
    expect((await fcReqP).requestId).toBe('req-2');

    const planP = service.getCampaignPlan(2026);
    httpMock.expectOne(`${base}/api/plans/2026`).flush({ campaign: 2026, scenarios: [] });
    expect((await planP).campaign).toBe(2026);

    const scP = service.generateScenarios({ campaign: 2026, parcels: [] });
    const scPost = httpMock.expectOne(`${base}/api/scenarios`);
    expect(scPost.request.method).toBe('POST');
    scPost.flush([]);
    await scP;

    const expP = service.getExperimentsSummary();
    httpMock.expectOne(`${base}/api/ml/experiments/summary`).flush({ best_model: 'xgboost' });
    expect((await expP).best_model).toBe('xgboost');

    const trP = service.triggerTraining({ fast_mode: true, allow_live_fetch: false });
    const trPost = httpMock.expectOne(`${base}/api/ml/train`);
    expect(trPost.request.method).toBe('POST');
    trPost.flush({ status: 'STARTED', fast_mode: true });
    expect((await trP).status).toBe('STARTED');

    const notifP = service.getNotifications();
    httpMock.expectOne(`${base}/api/notifications`).flush([]);
    await notifP;

    const readP = service.markNotificationRead('n1');
    const readReq = httpMock.expectOne(`${base}/api/notifications/n1/read`);
    expect(readReq.request.method).toBe('PUT');
    readReq.flush({ id: 'n1', status: 'READ' });
    expect((await readP).status).toBe('READ');
  });
});
