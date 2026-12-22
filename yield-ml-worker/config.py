import os
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent
DATA_RAW_DIR = Path(os.getenv("DATA_RAW_DIR", str(BASE_DIR / "data" / "raw")))
DATA_PROCESSED_DIR = Path(os.getenv("DATA_PROCESSED_DIR", str(BASE_DIR / "data" / "processed")))
ARTIFACTS_DIR = Path(os.getenv("ARTIFACTS_DIR", str(BASE_DIR / "artifacts")))

QCL_URL = os.getenv(
    "QCL_URL",
    "https://bulks-faostat.fao.org/production/Production_Crops_Livestock_E_All_Data_(Normalized).zip",
)
POWER_URL = os.getenv(
    "POWER_URL",
    "https://power.larc.nasa.gov/api/temporal/monthly/point",
)

RABBITMQ_HOST = os.getenv("RABBITMQ_HOST", "localhost")
RABBITMQ_PORT = int(os.getenv("RABBITMQ_PORT", "5672"))
RABBITMQ_USER = os.getenv("RABBITMQ_USER", "olivesmart")
RABBITMQ_PASS = os.getenv("RABBITMQ_PASS", "olivesmart_mq")

EXCHANGE = "olive.events"
QUEUE_FORECAST_REQUESTED = "q.ml.forecast.requested"
RK_FORECAST_REQUESTED = "forecast.requested"
RK_FORECAST_COMPLETED = "forecast.completed"

MLFLOW_TRACKING_URI = os.getenv("MLFLOW_TRACKING_URI", "http://localhost:5000")
MINIO_ENDPOINT = os.getenv("MINIO_ENDPOINT", "http://localhost:9000")
MINIO_ACCESS_KEY = os.getenv("MINIO_ROOT_USER", "olivesmart_minio")
MINIO_SECRET_KEY = os.getenv("MINIO_ROOT_PASSWORD", "olivesmart_minio_secret")
FORECAST_BUCKET = os.getenv("FORECAST_BUCKET", "olivesmart-forecasts")

DATASET_VERSION = os.getenv("DATASET_VERSION", "olv5-morocco-realclimate-sim-v2.0")
SYNTHETIC_PARCEL_DISAGGREGATION = True
RANDOM_SEED = 42

# Non-deployment safety thresholds (A1.6)
MAX_ALLOWED_MAE_KG_HA = float(os.getenv("MAX_ALLOWED_MAE_KG_HA", "900.0"))
MIN_ALLOWED_R2 = float(os.getenv("MIN_ALLOWED_R2", "0.45"))
MIN_ALLOWED_COVERAGE = float(os.getenv("MIN_ALLOWED_COVERAGE", "0.80"))

# Canonical feature order shared with yield-feature-service
FEATURE_COLUMNS = [
    "months_before_harvest",
    "area_ha",
    "age_years",
    "tree_count",
    "tree_density",
    "irrigation_encoded",
    "variety_encoded",
    "latitude",
    "longitude",
    "has_past_harvest",
    "prev_yield_kg_ha",
    "avg_hist_yield_kg_ha",
    "alternate_bearing_idx",
    "temp_mean_c",
    "precip_cum_mm",
    "solar_rad_mj",
    "rh_mean_pct",
    "ndvi_mean",
    "ndvi_peak",
    "ndwi_mean",
    "eta_mm",
    "water_stress_idx",
    "disease_risk_score",
]

# Optional drone observation features for the ablation study (2.3.4)
DRONE_FEATURES = [
    "drone_canopy_volume_m3",
    "drone_fruit_load_idx",
]
