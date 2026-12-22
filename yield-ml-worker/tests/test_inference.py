import json
import sys
from pathlib import Path
from unittest.mock import MagicMock

import joblib
import numpy as np
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import inference as inf
from config import FEATURE_COLUMNS


class _ConstantModel:
    def __init__(self, value: float):
        self.value = value

    def predict(self, X):
        return np.full(shape=(len(X),), fill_value=self.value, dtype=float)


class _LinearLikeModel:
    def __init__(self):
        self.feature_importances_ = np.linspace(0.01, 0.2, len(FEATURE_COLUMNS))

    def predict(self, X):
        arr = X.to_numpy(dtype=float)
        return 1200.0 + arr[:, 0] * 10.0 + arr[:, 5] * 250.0 + arr[:, 17] * 500.0


def _save_dummy_bundle(artifacts_dir: Path, model=None, q_low_val=900.0, q_high_val=2100.0, cqr_margin=120.0, version="dummy-v1"):
    artifacts_dir.mkdir(parents=True, exist_ok=True)
    bundle = {
        "model": model if model is not None else _LinearLikeModel(),
        "model_version": version,
        "dataset_version": "test-ds-v1",
        "q_low": _ConstantModel(q_low_val),
        "q_high": _ConstantModel(q_high_val),
        "cqr_margin": cqr_margin,
        "confidence": 0.90,
        "feature_columns": FEATURE_COLUMNS,
        "background_means": dict.fromkeys(FEATURE_COLUMNS, 1.0),
        "deployment_approved": True,
        "synthetic_parcel_disaggregation": True,
    }
    joblib.dump(bundle, artifacts_dir / "best_model_bundle.joblib")
    return bundle


def test_predict_bounds_and_metadata(monkeypatch, tmp_path):
    _save_dummy_bundle(tmp_path)
    monkeypatch.setattr(inf, "ARTIFACTS_DIR", tmp_path)
    monkeypatch.setattr(inf, "shap", None)

    engine = inf.YieldInferenceEngine()
    res = engine.predict(
        {
            "months_before_harvest": 3.0,
            "irrigation_encoded": 2.0,
            "ndvi_mean": 0.62,
        }
    )
    assert res["lowerKgHa"] <= res["estimateKgHa"] <= res["upperKgHa"]
    assert res["confidence"] == 0.90
    assert res["modelVersion"] == "dummy-v1"
    assert res["datasetVersion"] == "test-ds-v1"
    assert res["durationMs"] >= 1
    assert res["metrics"]["cqr_margin_kg_ha"] == 120.0
    assert res["metrics"]["interval_width_kg_ha"] == pytest.approx(res["upperKgHa"] - res["lowerKgHa"], abs=0.02)


def test_predict_clips_extreme_estimates(monkeypatch, tmp_path):
    _save_dummy_bundle(tmp_path, model=_ConstantModel(50.0), q_low_val=10.0, q_high_val=20.0, cqr_margin=0.0)
    monkeypatch.setattr(inf, "ARTIFACTS_DIR", tmp_path)
    monkeypatch.setattr(inf, "shap", None)

    engine = inf.YieldInferenceEngine()
    res = engine.predict({})
    assert res["estimateKgHa"] == 200.0
    assert res["lowerKgHa"] == 100.0
    assert res["upperKgHa"] == 260.0
    assert res["lowerKgHa"] <= res["estimateKgHa"] <= res["upperKgHa"]


def test_shap_ordering_with_tree_explainer(monkeypatch, tmp_path):
    _save_dummy_bundle(tmp_path)
    monkeypatch.setattr(inf, "ARTIFACTS_DIR", tmp_path)

    fake_shap = MagicMock()
    fake_explainer = MagicMock()
    shap_vals = np.zeros(len(FEATURE_COLUMNS))
    shap_vals[0] = -150.0
    shap_vals[5] = 320.5
    shap_vals[17] = -80.25
    fake_explainer.shap_values.return_value = shap_vals
    fake_shap.TreeExplainer.return_value = fake_explainer
    monkeypatch.setattr(inf, "shap", fake_shap)

    engine = inf.YieldInferenceEngine()
    res = engine.predict({"months_before_harvest": 3.0})
    exps = res["explanations"]
    assert len(exps) == 10
    assert exps[0]["featureName"] == FEATURE_COLUMNS[5]
    assert exps[0]["shapValue"] == pytest.approx(320.5)
    mags = [abs(item["shapValue"]) for item in exps]
    assert mags == sorted(mags, reverse=True)


def test_shap_fallback_when_explainer_fails(monkeypatch, tmp_path):
    _save_dummy_bundle(tmp_path)
    monkeypatch.setattr(inf, "ARTIFACTS_DIR", tmp_path)

    fake_shap = MagicMock()
    fake_explainer = MagicMock()
    fake_explainer.shap_values.side_effect = RuntimeError("shap boom")
    fake_shap.TreeExplainer.return_value = fake_explainer
    monkeypatch.setattr(inf, "shap", fake_shap)

    engine = inf.YieldInferenceEngine()
    res = engine.predict({"irrigation_encoded": 3.0, "ndvi_mean": 0.2})
    exps = res["explanations"]
    assert len(exps) == 10
    mags = [abs(item["shapValue"]) for item in exps]
    assert mags == sorted(mags, reverse=True)
    assert exps[0]["featureName"] in ("irrigation_encoded", "ndvi_mean")


def test_missing_and_invalid_features(monkeypatch, tmp_path):
    _save_dummy_bundle(tmp_path)
    monkeypatch.setattr(inf, "ARTIFACTS_DIR", tmp_path)
    monkeypatch.setattr(inf, "shap", None)

    engine = inf.YieldInferenceEngine()
    # Missing features fall back to background_means (all 1.0)
    res_empty = engine.predict({})
    res_defaults = engine.predict(dict.fromkeys(FEATURE_COLUMNS, 1.0))
    assert res_empty["estimateKgHa"] == res_defaults["estimateKgHa"]

    with pytest.raises(ValueError):
        engine.predict({"ndvi_mean": "not-a-number"})


def test_reload_and_ensure_loaded_bootstrap(monkeypatch, tmp_path):
    monkeypatch.setattr(inf, "ARTIFACTS_DIR", tmp_path)
    monkeypatch.setattr(inf, "shap", None)

    called = {"count": 0}

    def _fake_train(fast_mode=True, allow_live_fetch=True):
        called["count"] += 1
        _save_dummy_bundle(tmp_path, version="bootstrapped-v1")
        return {"best_model": "ridge", "model_version": "bootstrapped-v1"}

    monkeypatch.setattr(inf, "run_experiments_and_train", _fake_train)

    engine = inf.YieldInferenceEngine()
    assert called["count"] == 1
    assert engine.bundle["model_version"] == "bootstrapped-v1"

    _save_dummy_bundle(tmp_path, version="reloaded-v2")
    engine.reload()
    assert engine.bundle["model_version"] == "reloaded-v2"


def test_get_experiments_report_reads_or_bootstraps(monkeypatch, tmp_path):
    _save_dummy_bundle(tmp_path)
    monkeypatch.setattr(inf, "ARTIFACTS_DIR", tmp_path)
    monkeypatch.setattr(inf, "shap", None)

    fake_report = {"best_model": "xgboost", "model_version": "xgboost-v2"}
    monkeypatch.setattr(inf, "run_experiments_and_train", lambda **kw: fake_report)

    engine = inf.YieldInferenceEngine()
    assert engine.get_experiments_report() == fake_report

    report_path = tmp_path / "experiments_report.json"
    saved = {"best_model": "catboost", "model_version": "catboost-v2"}
    report_path.write_text(json.dumps(saved), encoding="utf-8")
    assert engine.get_experiments_report() == saved
