export type UserRole = 'FARMER' | 'AGRONOMIST' | 'DATA_SCIENTIST' | 'ADMIN';

export interface AuthSession {
  accessToken: string;
  username: string;
  roles: UserRole[];
  parcelIds: string[];
  expiresAt?: number;
}

export interface GeoJsonPolygon {
  type: 'Polygon';
  coordinates: number[][][];
}

export interface Farm {
  id: string;
  name: string;
  region: string;
  ownerId: string;
}

export type IrrigationMode = 'RAINFED' | 'DRIP' | 'SURFACE' | 'MIXED';

export interface Parcel {
  id: string;
  farmId: string;
  farmName: string;
  region: string;
  ownerId: string;
  name: string;
  areaHa: number;
  geometry: GeoJsonPolygon | null;
  centroidLat: number;
  centroidLon: number;
  variety: string;
  ageYears: number;
  irrigationMode: IrrigationMode;
  treeCount: number;
  treeDensityPerHa: number;
}

export interface CreateParcelRequest {
  farmId: string;
  name: string;
  areaHa: number;
  geometry: GeoJsonPolygon;
  variety: string;
  ageYears: number;
  irrigationMode: IrrigationMode;
  treeCount: number;
}

export interface CreateFarmRequest {
  name: string;
  region: string;
  ownerId?: string;
}

export interface Harvest {
  id: string;
  parcelId: string;
  campaign: number;
  harvestDate: string;
  quantityKg: number;
  areaHa: number;
  yieldKgHa: number;
  status: 'DECLARED' | 'VALIDATED' | 'REJECTED';
  declaredBy: string;
  validatedAt: string | null;
  rejectionReason: string | null;
}

export type DataProvenance = 'LIVE' | 'FALLBACK' | 'PROXY';

export interface ShapItem {
  featureName: string;
  shapValue: number;
}

export interface Forecast {
  requestId: string;
  forecastId: string | null;
  parcelId: string;
  campaign: number;
  forecastDate: string;
  featureSetId: string;
  datasetVersion: string;
  modelVersion: string;
  status: 'PENDING' | 'COMPLETED' | 'FAILED';
  estimateKgHa: number | null;
  lowerKgHa: number | null;
  upperKgHa: number | null;
  confidence: number | null;
  resultUri: string | null;
  durationMs: number | null;
  disclaimer: string;
  errorCode: string | null;
  createdAt: string;
  explanations: ShapItem[];
  sourceProvenance?: Record<string, DataProvenance>;
}

export interface ForecastAcceptedResponse {
  requestId: string;
  status: string;
}

export interface PlanItem {
  id: string;
  parcelId: string;
  region: string;
  areaHa: number;
  plannedDate: string;
  expectedKg: number;
  actualKg: number | null;
  gapPct: number | null;
}

export interface Scenario {
  id: string;
  campaign: number;
  type: 'PRUDENT' | 'MEDIAN' | 'OPTIMISTIC';
  totalKg: number;
  laborNeeds: number;
  logistics: string;
  plans: PlanItem[];
}

export interface CampaignPlan {
  campaign: number;
  scenarios: Scenario[];
  regionalBiasPct: Record<string, number>;
}

export interface NotificationItem {
  id: string;
  userId: string;
  parcelId: string;
  type: 'FORECAST_READY' | 'PLAN_GAP' | 'MISSING_DATA';
  message: string;
  status: 'UNREAD' | 'READ';
  createdAt: string;
}

export interface ModelMetrics {
  mae_kg_ha?: number;
  rmse_kg_ha?: number;
  robust_rel_error_pct?: number;
  r2?: number;
  train_time_s?: number;
  inference_latency_ms?: number;
  ram_mb?: number;
  interval_coverage?: number;
  avg_interval_width_kg_ha?: number;
  [key: string]: number | undefined;
}

export interface BiasMetrics {
  count?: number;
  mae_kg_ha: number;
  bias_kg_ha?: number;
  bias_pct: number;
}

export interface ExperimentsReport {
  generated_at: string;
  dataset_version: string;
  dataset_rows: number;
  random_seed?: number;
  best_model: string;
  model_version: string;
  deployment_approved: boolean;
  deployment_gate_failures: string[];
  conformal_cqr_margin_kg_ha: number;
  target_confidence: number;
  model_comparison: Record<string, ModelMetrics>;
  inter_region_test: Record<string, number | string>;
  horizon_comparison: Record<string, ModelMetrics>;
  ablation_study: Record<string, ModelMetrics>;
  history_dependency: Record<string, ModelMetrics>;
  bias_analysis: Record<string, Record<string, BiasMetrics>>;
  global_shap_importance: Record<string, number>;
  data_source_note?: string;
  synthetic_disaggregation?: boolean;
  is_synthetic_parcel_disaggregation?: boolean;
}

export type TabKey = 'map' | 'harvests' | 'forecasts' | 'planning' | 'ml' | 'notifications';

export interface DemoAccount {
  roleLabel: string;
  username: string;
  password: string;
  hint: string;
}
