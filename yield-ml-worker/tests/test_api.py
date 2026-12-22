import sys
from pathlib import Path
from unittest.mock import MagicMock

import pytest
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import main


@pytest.fixture
def client(monkeypatch):
    monkeypatch.setattr(main.rabbit_worker, "start", lambda: None)
    monkeypatch.setattr(main.rabbit_worker, "stop", lambda: None)
    monkeypatch.setattr(main.rabbit_worker, "connected", True)
    main.training_state.update({"running": False, "last_status": "idle", "last_error": None})

    fake_bundle = {
        "model_version": "xgboost-v2",
        "dataset_version": "olv5-test",
        "deployment_approved": True,
    }
    monkeypatch.setattr(main.engine, "bundle", fake_bundle)

    fake_report = {
        "best_model": "xgboost",
        "model_version": "xgboost-v2",
        "dataset_version": "olv5-test",
        "synthetic_parcel_disaggregation": True,
        "model_selection_split": "calibration_val_2022_2023",
        "skipped_models": {},
        "deployment_approved": True,
        "deployment_gate_failures": [],
        "model_comparison": {"xgboost": {"mae_kg_ha": 150.0, "r2": 0.91}},
    }
    monkeypatch.setattr(main.engine, "get_experiments_report", lambda: fake_report)

    def _fake_predict(features, model_version=None):
        return {
            "estimateKgHa": 1650.0,
            "lowerKgHa": 1400.0,
            "upperKgHa": 1900.0,
            "confidence": 0.90,
            "explanations": [{"featureName": "ndvi_mean", "shapValue": 120.5}],
            "modelVersion": model_version or "xgboost-v2",
            "datasetVersion": "olv5-test",
            "durationMs": 12,
            "metrics": {"cqr_margin_kg_ha": 85.0, "interval_width_kg_ha": 500.0},
        }

    monkeypatch.setattr(main.engine, "predict", _fake_predict)
    with TestClient(main.app) as c:
        yield c


def test_health_endpoint(client):
    resp = client.get("/health")
    assert resp.status_code == 200
    body = resp.json()
    assert body["status"] == "UP"
    assert body["modelVersion"] == "xgboost-v2"
    assert body["rabbitmqConnected"] is True
    assert body["trainingRunning"] is False


def test_metrics_endpoint(client):
    resp = client.get("/metrics")
    assert resp.status_code == 200
    assert "text/plain" in resp.headers["content-type"]
    assert "olivesmart_ml_inferences_total" in resp.text


def test_models_endpoint(client):
    resp = client.get("/models")
    assert resp.status_code == 200
    body = resp.json()
    assert body["activeModel"] == "xgboost"
    assert body["activeModelVersion"] == "xgboost-v2"
    assert "xgboost" in body["models"]
    assert body["deploymentApproved"] is True


def test_experiments_summary_endpoint(client):
    resp = client.get("/experiments/summary")
    assert resp.status_code == 200
    body = resp.json()
    assert body["best_model"] == "xgboost"
    assert body["model_selection_split"] == "calibration_val_2022_2023"


def test_predict_endpoint(client):
    resp = client.post(
        "/predict",
        json={"features": {"ndvi_mean": 0.58, "months_before_harvest": 3.0}, "modelVersion": "xgboost-v2"},
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["lowerKgHa"] <= body["estimateKgHa"] <= body["upperKgHa"]
    assert body["modelVersion"] == "xgboost-v2"
    assert "disclaimer" in body


def test_train_endpoint_triggers_mocked_background_task(client, monkeypatch):
    mock_train = MagicMock(return_value={"best_model": "xgboost"})
    mock_reload = MagicMock()
    monkeypatch.setattr(main, "run_experiments_and_train", mock_train)
    monkeypatch.setattr(main.engine, "reload", mock_reload)

    resp = client.post("/train", json={"fast_mode": True, "allow_live_fetch": False})
    assert resp.status_code == 202
    assert resp.json() == {"status": "TRAINING_STARTED", "fast_mode": True}
    mock_train.assert_called_once_with(fast_mode=True, allow_live_fetch=False)
    mock_reload.assert_called_once()
    assert main.training_state["running"] is False
    assert main.training_state["last_status"] == "completed"


def test_train_endpoint_already_running(client, monkeypatch):
    main.training_state["running"] = True
    mock_train = MagicMock()
    monkeypatch.setattr(main, "run_experiments_and_train", mock_train)

    resp = client.post("/train", json={"fast_mode": True})
    assert resp.status_code == 202
    assert resp.json() == {"status": "ALREADY_RUNNING"}
    mock_train.assert_not_called()


def test_run_training_bg_handles_failure(monkeypatch):
    main.training_state.update({"running": False, "last_status": "idle", "last_error": None})

    def _boom(**kwargs):
        raise RuntimeError("training failed")

    monkeypatch.setattr(main, "run_experiments_and_train", _boom)
    main._run_training_bg(fast_mode=True, allow_live_fetch=False)
    assert main.training_state["running"] is False
    assert main.training_state["last_status"] == "failed"
    assert "training failed" in main.training_state["last_error"]
