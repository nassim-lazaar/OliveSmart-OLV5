"""
FastAPI Service for OliveSmart [OLV-5] Python ML Worker (`yield-ml-worker`, port 8090).
Exposes health, Prometheus metrics, synchronous prediction, model registry info,
scientific experiment reports (comparison, ablation, horizons, bias), and retraining trigger.
"""

from __future__ import annotations

import logging
import threading
from contextlib import asynccontextmanager
from typing import Any

from fastapi import BackgroundTasks, FastAPI, Response
from prometheus_client import CONTENT_TYPE_LATEST, Counter, Histogram, generate_latest
from pydantic import BaseModel, Field

from earth_obs import fetch_parcel_earth_obs
from inference import YieldInferenceEngine
from train_pipeline import run_experiments_and_train
from worker import ForecastRabbitWorker

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s [%(name)s] %(message)s")
logger = logging.getLogger("olivesmart.api")

INFERENCE_COUNTER = Counter("olivesmart_ml_inferences_total", "Total yield forecasts executed", ["status"])
INFERENCE_LATENCY = Histogram("olivesmart_ml_inference_seconds", "Yield forecast inference duration in seconds")

engine = YieldInferenceEngine()
training_lock = threading.Lock()
training_state: dict[str, Any] = {"running": False, "last_status": "idle", "last_error": None}


def _record_metric(status: str, duration_s: float) -> None:
    INFERENCE_COUNTER.labels(status=status).inc()
    if duration_s > 0:
        INFERENCE_LATENCY.observe(duration_s)


rabbit_worker = ForecastRabbitWorker(engine=engine, on_inference_metric=_record_metric)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    rabbit_worker.start()
    yield
    rabbit_worker.stop()


app = FastAPI(
    title="OliveSmart OLV-5 Yield ML Worker",
    description="Worker IA Python (Ridge, Random Forest, XGBoost, CatBoost, ResMLP PyTorch) avec intervalles conformes et SHAP",
    version="2.0.0",
    lifespan=lifespan,
)

# CORS is enforced centrally by api-gateway (avoid duplicate Access-Control-Allow-Origin headers)


class PredictRequest(BaseModel):
    features: dict[str, float] = Field(default_factory=dict)
    modelVersion: str | None = None


class TrainRequest(BaseModel):
    fast_mode: bool = False
    allow_live_fetch: bool = True


class EarthObsRequest(BaseModel):
    lat: float = Field(..., ge=-90.0, le=90.0)
    lon: float = Field(..., ge=-180.0, le=180.0)
    start_date: str = Field(..., pattern=r"^\d{4}-\d{2}-\d{2}$")
    end_date: str = Field(..., pattern=r"^\d{4}-\d{2}-\d{2}$")
    bbox: list[float] | None = Field(default=None, min_length=4, max_length=4)


@app.get("/health")
def health():
    return {
        "status": "UP",
        "modelVersion": engine.bundle.get("model_version") if engine.bundle else None,
        "datasetVersion": engine.bundle.get("dataset_version") if engine.bundle else None,
        "deploymentApproved": engine.bundle.get("deployment_approved") if engine.bundle else False,
        "rabbitmqConnected": rabbit_worker.connected,
        "trainingRunning": training_state["running"],
    }


@app.get("/metrics")
def metrics():
    return Response(generate_latest(), media_type=CONTENT_TYPE_LATEST)


@app.get("/models")
def list_models():
    report = engine.get_experiments_report()
    return {
        "activeModel": report.get("best_model"),
        "activeModelVersion": report.get("model_version"),
        "datasetVersion": report.get("dataset_version"),
        "syntheticParcelDisaggregation": report.get("synthetic_parcel_disaggregation", True),
        "modelSelectionSplit": report.get("model_selection_split"),
        "skippedModels": report.get("skipped_models", {}),
        "deploymentApproved": report.get("deployment_approved"),
        "deploymentGateFailures": report.get("deployment_gate_failures", []),
        "models": report.get("model_comparison", {}),
    }


@app.get("/experiments/summary")
def experiments_summary():
    return engine.get_experiments_report()


@app.post("/predict")
def predict(req: PredictRequest):
    result = engine.predict(req.features, req.modelVersion)
    _record_metric("success", result["durationMs"] / 1000.0)
    result["disclaimer"] = "Prévision statistique avec intervalle de prédiction — sans garantie de rendement."
    return result


@app.post("/earth-obs/parcel")
def earth_obs_parcel(req: EarthObsRequest):
    return fetch_parcel_earth_obs(
        lat=req.lat,
        lon=req.lon,
        start_date=req.start_date,
        end_date=req.end_date,
        bbox=req.bbox,
    )


def _run_training_bg(fast_mode: bool, allow_live_fetch: bool) -> None:
    if not training_lock.acquire(blocking=False):
        return
    training_state.update({"running": True, "last_status": "running", "last_error": None})
    try:
        run_experiments_and_train(fast_mode=fast_mode, allow_live_fetch=allow_live_fetch)
        engine.reload()
        training_state.update({"running": False, "last_status": "completed"})
    except Exception as exc:
        logger.exception("Training pipeline failed")
        training_state.update({"running": False, "last_status": "failed", "last_error": str(exc)})
    finally:
        training_lock.release()


@app.post("/train", status_code=202)
def trigger_training(req: TrainRequest, background_tasks: BackgroundTasks):
    if training_state["running"]:
        return {"status": "ALREADY_RUNNING"}
    background_tasks.add_task(_run_training_bg, req.fast_mode, req.allow_live_fetch)
    return {"status": "TRAINING_STARTED", "fast_mode": req.fast_mode}
