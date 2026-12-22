import sys
from pathlib import Path
from unittest.mock import MagicMock

import numpy as np
import pandas as pd
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import train_pipeline as tp
from config import FEATURE_COLUMNS


def _make_xy(n: int = 40):
    rng = np.random.default_rng(7)
    X = pd.DataFrame(rng.normal(0, 1, size=(n, len(FEATURE_COLUMNS))), columns=FEATURE_COLUMNS)
    y = 1500.0 + 180.0 * X["ndvi_mean"].to_numpy() + 120.0 * X["irrigation_encoded"].to_numpy() + rng.normal(0, 20, n)
    return X, y


def test_campaign_mean_baseline():
    X, y = _make_xy(20)
    m = tp.CampaignMeanBaseline().fit(X, y)
    preds = m.predict(X.iloc[:5])
    assert preds.shape == (5,)
    assert np.allclose(preds, np.mean(y))


def test_robust_relative_error_and_compute_metrics():
    y_true = np.array([1000.0, 2000.0, 1500.0])
    y_pred = np.array([1100.0, 1900.0, 1500.0])
    rre = tp.robust_relative_error_pct(y_true, y_pred)
    assert rre == pytest.approx(5.0)
    metrics = tp.compute_metrics(y_true, y_pred)
    assert set(metrics.keys()) == {"mae_kg_ha", "rmse_kg_ha", "robust_rel_error_pct", "r2"}
    assert metrics["mae_kg_ha"] == pytest.approx(66.67, abs=0.01)


def test_pytorch_mlp_unfitted_raises():
    mlp = tp.PyTorchMLPRegressor()
    X, _ = _make_xy(5)
    with pytest.raises(RuntimeError, match="not fitted"):
        mlp.predict(X)


def test_current_ram_mb_and_without_psutil(monkeypatch):
    assert tp._current_ram_mb() >= 0.0
    monkeypatch.setattr(tp, "psutil", None)
    assert tp._current_ram_mb() == 0.0


def test_fit_quantile_and_predict_interval():
    X, y = _make_xy(60)
    X_tr, y_tr = X.iloc[:40], y[:40]
    X_cal, y_cal = X.iloc[40:], y[40:]
    point = tp.CampaignMeanBaseline().fit(X_tr, y_tr)
    q_low, q_high, margin = tp._fit_quantile_and_conformal(X_tr, y_tr, X_cal, y_cal, point, alpha=0.10)
    assert margin >= 0.0
    est, low, high = tp._predict_interval(point, q_low, q_high, margin, X_cal)
    assert (low <= est).all()
    assert (est <= high).all()
    assert (low >= 100.0).all()


def test_tune_xgboost_and_catboost_unavailable_fallbacks(monkeypatch):
    X, y = _make_xy(30)
    monkeypatch.setattr(tp, "xgb", None)
    name, model = tp._tune_xgboost(X.iloc[:20], y[:20], X.iloc[20:], y[20:], n_trials=0)
    assert name == "gradient_boosting_sklearn"
    assert model.predict(X.iloc[:3]).shape == (3,)

    monkeypatch.setattr(tp, "CatBoostRegressor", None)
    assert tp._tune_catboost(X.iloc[:20], y[:20], X.iloc[20:], y[20:], n_trials=0) is None


def test_compute_bias_by_group():
    df = pd.DataFrame(
        {
            "region": ["Fes-Meknes", "Fes-Meknes", "Oriental"],
            "yield_kg_ha": [1500.0, 1700.0, 1200.0],
        }
    )
    preds = np.array([1550.0, 1650.0, 1300.0])
    bias = tp._compute_bias_by_group(df, preds, "region")
    assert set(bias.keys()) == {"Fes-Meknes", "Oriental"}
    assert bias["Fes-Meknes"]["count"] == 2
    assert bias["Oriental"]["bias_kg_ha"] == pytest.approx(100.0)
    assert tp._compute_bias_by_group(df, preds, "missing_col") == {}


def test_compute_global_importance_variants(monkeypatch):
    X, y = _make_xy(20)
    # 1. Tree model with feature_importances_ (without shap)
    monkeypatch.setattr(tp, "shap", None)
    tree = MagicMock()
    tree.feature_importances_ = np.linspace(0.0, 1.0, len(FEATURE_COLUMNS))
    imp_tree = tp._compute_global_importance(tree, X, y)
    assert len(imp_tree) == len(FEATURE_COLUMNS)

    # 2. Linear/baseline model permutation fallback
    base = tp.CampaignMeanBaseline().fit(X, y)
    imp_perm = tp._compute_global_importance(base, X, y)
    assert len(imp_perm) == len(FEATURE_COLUMNS)

    # 3. Error handled gracefully
    broken = MagicMock(spec=[])
    broken.predict = MagicMock(side_effect=RuntimeError("boom"))
    assert tp._compute_global_importance(broken, X, y) == {}
