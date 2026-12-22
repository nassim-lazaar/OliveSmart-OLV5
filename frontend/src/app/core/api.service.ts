import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import {
  CampaignPlan,
  CreateFarmRequest,
  CreateParcelRequest,
  ExperimentsReport,
  Farm,
  Forecast,
  ForecastAcceptedResponse,
  Harvest,
  NotificationItem,
  Parcel,
  Scenario,
} from './models';

export interface ParcelScenarioInput {
  parcelId: string;
  region: string;
  areaHa: number;
  estimateKgHa: number;
  lowerKgHa: number;
  upperKgHa: number;
  plannedDate: string;
}

@Injectable({ providedIn: 'root' })
export class OliveApiService {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiGatewayUrl;

  extractErrorMessage(err: unknown): string {
    if (err instanceof HttpErrorResponse) {
      if (err.status === 0) {
        return 'Passerelle API inaccessible (http://localhost:8080). Vérifiez que Docker / API Gateway est démarré.';
      }
      const body = err.error;
      if (body && typeof body === 'object') {
        const record = body as Record<string, unknown>;
        const msg = record['message'] ?? record['error'] ?? record['detail'];
        if (typeof msg === 'string' && msg.trim().length > 0) {
          return msg;
        }
      }
      if (typeof body === 'string' && body.trim().length > 0) {
        return body;
      }
      return `Erreur API (${err.status}) : ${err.statusText || 'Requête refusée'}`;
    }
    if (err instanceof Error) {
      return err.message;
    }
    return 'Erreur inattendue lors de la communication avec le serveur.';
  }

  // Farms & Parcels (farm-service)
  getFarms(): Promise<Farm[]> {
    return firstValueFrom(this.http.get<Farm[]>(`${this.base}/api/farms`));
  }

  createFarm(payload: CreateFarmRequest): Promise<Farm> {
    return firstValueFrom(this.http.post<Farm>(`${this.base}/api/farms`, payload));
  }

  getParcels(): Promise<Parcel[]> {
    return firstValueFrom(this.http.get<Parcel[]>(`${this.base}/api/parcels`));
  }

  createParcel(payload: CreateParcelRequest): Promise<Parcel> {
    return firstValueFrom(this.http.post<Parcel>(`${this.base}/api/parcels`, payload));
  }

  // Harvests (harvest-record-service)
  getHarvests(): Promise<Harvest[]> {
    return firstValueFrom(this.http.get<Harvest[]>(`${this.base}/api/harvests`));
  }

  declareHarvest(payload: {
    parcelId: string;
    campaign: number;
    harvestDate: string;
    quantityKg: number;
  }): Promise<Harvest> {
    return firstValueFrom(this.http.post<Harvest>(`${this.base}/api/harvests`, payload));
  }

  validateHarvest(id: string): Promise<Harvest> {
    return firstValueFrom(this.http.put<Harvest>(`${this.base}/api/harvests/${id}/validate`, {}));
  }

  rejectHarvest(id: string, reason?: string): Promise<Harvest> {
    const query = reason?.trim() ? `?reason=${encodeURIComponent(reason.trim())}` : '';
    return firstValueFrom(
      this.http.put<Harvest>(`${this.base}/api/harvests/${id}/reject${query}`, {})
    );
  }

  // Forecasts (yield-forecast-service)
  getForecasts(): Promise<Forecast[]> {
    return firstValueFrom(this.http.get<Forecast[]>(`${this.base}/api/yield-forecasts`));
  }

  getForecastById(requestId: string): Promise<Forecast> {
    return firstValueFrom(
      this.http.get<Forecast>(`${this.base}/api/yield-forecasts/${requestId}`)
    );
  }

  requestForecast(payload: {
    parcelId: string;
    campaign: number;
    forecastDate: string;
  }): Promise<ForecastAcceptedResponse> {
    return firstValueFrom(
      this.http.post<ForecastAcceptedResponse>(`${this.base}/api/yield-forecasts`, payload)
    );
  }

  // Planning (harvest-planning-service)
  getCampaignPlan(campaign: number): Promise<CampaignPlan> {
    return firstValueFrom(this.http.get<CampaignPlan>(`${this.base}/api/plans/${campaign}`));
  }

  generateScenarios(payload: {
    campaign: number;
    parcels: ParcelScenarioInput[];
  }): Promise<Scenario[]> {
    return firstValueFrom(this.http.post<Scenario[]>(`${this.base}/api/scenarios`, payload));
  }

  // ML Lab (yield-ml-worker via /api/ml/** StripPrefix=2)
  getExperimentsSummary(): Promise<ExperimentsReport> {
    return firstValueFrom(
      this.http.get<ExperimentsReport>(`${this.base}/api/ml/experiments/summary`)
    );
  }

  triggerTraining(payload: {
    fast_mode: boolean;
    allow_live_fetch: boolean;
  }): Promise<{ status: string; fast_mode?: boolean }> {
    return firstValueFrom(
      this.http.post<{ status: string; fast_mode?: boolean }>(
        `${this.base}/api/ml/train`,
        payload
      )
    );
  }

  // Notifications (notification-service)
  getNotifications(): Promise<NotificationItem[]> {
    return firstValueFrom(
      this.http.get<NotificationItem[]>(`${this.base}/api/notifications`)
    );
  }

  markNotificationRead(id: string): Promise<NotificationItem> {
    return firstValueFrom(
      this.http.put<NotificationItem>(`${this.base}/api/notifications/${id}/read`, {})
    );
  }
}
