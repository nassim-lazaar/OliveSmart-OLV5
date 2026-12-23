"""
Scientific Training, Optimization, Ablation & Calibration Pipeline for OliveSmart [OLV-5].
Implements Catalogue A1.6 & Sujet 2.3 (Sections 2.3.3 - 2.3.6) with strict methodological hygiene:
  - Honest model labels (NO XGBoost -> sklearn GBR label spoofing)
  - Models: baseline_mean, ridge, random_forest, xgboost (or gradient_boosting_sklearn if absent),
    catboost (when installed), and resmlp_pytorch (Residual Tabular MLP: LayerNorm + SiLU +
    skip connection + AdamW + CosineAnnealingLR, with lazy torch import)
  - Chronological split by campaign + distinct inter-region holdout (Oriental)
  - Model selection strictly on calibration/validation split (X_cal, 2022-2023) — NEVER on X_test
  - Horizon comparison: 6 months vs 3 months vs 1 month before harvest
  - Ablation study: history_only vs weather_only vs weather_plus_satellite vs full_standard vs full_plus_drone
  - With vs without past harvest history evaluation
  - Quantile regression + Conformalized Quantile Regression (CQR) calibrated intervals
  - Bias analysis by region, variety, and irrigation mode
  - Predictive quality + compute cost (train time, inference latency, RAM)
  - Non-deployment threshold gates & explicit synthetic_parcel_disaggregation provenance flag
"""

from __future__ import annotations

import importlib.util
import json
import logging
import os
import time
from datetime import UTC, datetime
from typing import Any

import joblib
import numpy as np
import pandas as pd
from sklearn.base import BaseEstimator, RegressorMixin
from sklearn.ensemble import GradientBoostingRegressor, RandomForestRegressor
from sklearn.linear_model import Ridge
from sklearn.metrics import mean_absolute_error, r2_score, root_mean_squared_error
from sklearn.pipeline import Pipeline
from sklearn.preprocessing import StandardScaler

from config import (
    ARTIFACTS_DIR,
    DATASET_VERSION,
    DRONE_FEATURES,
    FEATURE_COLUMNS,
    MAX_ALLOWED_MAE_KG_HA,
    MIN_ALLOWED_COVERAGE,
    MIN_ALLOWED_R2,
    MLFLOW_TRACKING_URI,
    RANDOM_SEED,
    SYNTHETIC_PARCEL_DISAGGREGATION,
)
from data_pipeline import build_parcel_campaign_dataset

logger = logging.getLogger("olivesmart.train")

try:
    import psutil
except ImportError:
    psutil = None

try:
    import xgboost as xgb
except ImportError:
    xgb = None

try:
    from catboost import CatBoostRegressor
except ImportError:
    CatBoostRegressor = None

try:
    import optuna
    optuna.logging.set_verbosity(optuna.logging.WARNING)
except ImportError:
    optuna = None

try:
    import shap
except ImportError:
    shap = None

try:
    import mlflow
except ImportError:
    mlflow = None


def _torch_available() -> bool:
    return importlib.util.find_spec("torch") is not None


class CampaignMeanBaseline(BaseEstimator, RegressorMixin):
    def fit(self, X, y):
        self.mean_ = float(np.mean(y))
        return self

    def predict(self, X):
        return np.full(shape=(len(X),), fill_value=self.mean_, dtype=float)


def _build_resmlp_module(in_dim: int, hidden_dim: int, n_blocks: int, dropout: float):
    """Builds a PyTorch Residual Tabular MLP using lazy torch import."""
    import torch
    import torch.nn as nn

    class _ResBlock(nn.Module):
        def __init__(self, dim: int, drop: float) -> None:
            super().__init__()
            self.block = nn.Sequential(
                nn.LayerNorm(dim),
                nn.Linear(dim, dim),
                nn.SiLU(),
                nn.Dropout(drop),
                nn.Linear(dim, dim),
                nn.Dropout(drop),
            )

        def forward(self, x: torch.Tensor) -> torch.Tensor:
            return x + self.block(x)

    class _ResMLP(nn.Module):
        def __init__(self) -> None:
            super().__init__()
            self.in_proj = nn.Sequential(
                nn.Linear(in_dim, hidden_dim),
                nn.LayerNorm(hidden_dim),
                nn.SiLU(),
            )
            self.blocks = nn.Sequential(*[_ResBlock(hidden_dim, dropout) for _ in range(n_blocks)])
            self.head = nn.Sequential(
                nn.LayerNorm(hidden_dim),
                nn.SiLU(),
                nn.Linear(hidden_dim, 1),
            )

        def forward(self, x: torch.Tensor) -> torch.Tensor:
            h = self.in_proj(x)
            h = self.blocks(h)
            return self.head(h)

    return _ResMLP()


class PyTorchMLPRegressor(BaseEstimator, RegressorMixin):
    """Residual Tabular MLP (ResMLP: LayerNorm + SiLU + skip connection + AdamW + CosineAnnealingLR).

    PyTorch is lazily imported inside fit()/predict() and model weights are stored as
    plain NumPy arrays so FastAPI idles lightly and joblib.load() does not trigger torch import.
    """

    def __init__(
        self,
        hidden_dim: int = 128,
        n_blocks: int = 2,
        lr: float = 3e-3,
        weight_decay: float = 1e-3,
        dropout: float = 0.15,
        batch_size: int = 64,
        epochs: int = 60,
    ):
        self.hidden_dim = hidden_dim
        self.n_blocks = n_blocks
        self.lr = lr
        self.weight_decay = weight_decay
        self.dropout = dropout
        self.batch_size = batch_size
        self.epochs = epochs
        self.scaler_ = StandardScaler()
        self.y_mean_ = 0.0
        self.y_std_ = 1.0
        self.in_dim_ = 0
        self.weights_: dict[str, np.ndarray] | None = None

    def fit(self, X, y, X_val=None, y_val=None):
        import torch
        import torch.nn as nn
        from torch.utils.data import DataLoader, TensorDataset

        torch.manual_seed(RANDOM_SEED)
        Xs = self.scaler_.fit_transform(np.asarray(X, dtype=np.float32))
        y_arr = np.asarray(y, dtype=np.float32)
        self.in_dim_ = int(Xs.shape[1])
        self.y_mean_ = float(y_arr.mean())
        self.y_std_ = float(max(1.0, y_arr.std()))
        ys = (y_arr - self.y_mean_) / self.y_std_

        net = _build_resmlp_module(self.in_dim_, self.hidden_dim, self.n_blocks, self.dropout)
        optimizer = torch.optim.AdamW(net.parameters(), lr=self.lr, weight_decay=self.weight_decay)
        scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(
            optimizer, T_max=max(1, self.epochs), eta_min=self.lr * 0.05
        )
        loss_fn = nn.HuberLoss(delta=1.0)
        ds = TensorDataset(torch.from_numpy(Xs), torch.from_numpy(ys).unsqueeze(1))
        loader = DataLoader(ds, batch_size=self.batch_size, shuffle=True)

        best_val = float("inf")
        best_state = {k: v.detach().cpu().numpy().copy() for k, v in net.state_dict().items()}
        patience, bad = 12, 0

        if X_val is not None and y_val is not None:
            Xv = torch.from_numpy(self.scaler_.transform(np.asarray(X_val, dtype=np.float32)))
            yv = torch.from_numpy(
                (np.asarray(y_val, dtype=np.float32) - self.y_mean_) / self.y_std_
            ).unsqueeze(1)
        else:
            Xv, yv = None, None

        for _ in range(self.epochs):
            net.train()
            for bx, by in loader:
                optimizer.zero_grad()
                pred = net(bx)
                loss = loss_fn(pred, by)
                loss.backward()
                torch.nn.utils.clip_grad_norm_(net.parameters(), 2.0)
                optimizer.step()
            scheduler.step()

            if Xv is not None:
                net.eval()
                with torch.no_grad():
                    vloss = float(loss_fn(net(Xv), yv).item())
                if vloss < best_val:
                    best_val = vloss
                    best_state = {k: v.detach().cpu().numpy().copy() for k, v in net.state_dict().items()}
                    bad = 0
                else:
                    bad += 1
                    if bad >= patience:
                        break
            else:
                best_state = {k: v.detach().cpu().numpy().copy() for k, v in net.state_dict().items()}

        self.weights_ = best_state
        return self

    def predict(self, X):
        import torch

        if self.weights_ is None:
            raise RuntimeError("PyTorchMLPRegressor is not fitted")
        net = _build_resmlp_module(self.in_dim_, self.hidden_dim, self.n_blocks, self.dropout)
        state = {k: torch.from_numpy(v) for k, v in self.weights_.items()}
        net.load_state_dict(state)
        net.eval()
        Xs = torch.from_numpy(self.scaler_.transform(np.asarray(X, dtype=np.float32)))
        with torch.no_grad():
            preds = net(Xs).squeeze(1).numpy()
        return preds * self.y_std_ + self.y_mean_


def robust_relative_error_pct(y_true: np.ndarray, y_pred: np.ndarray) -> float:
    denom = np.maximum(np.abs(y_true), 100.0)
    return float(np.median(np.abs(y_true - y_pred) / denom) * 100.0)


def compute_metrics(y_true: np.ndarray, y_pred: np.ndarray) -> dict[str, float]:
    return {
        "mae_kg_ha": round(float(mean_absolute_error(y_true, y_pred)), 2),
        "rmse_kg_ha": round(float(root_mean_squared_error(y_true, y_pred)), 2),
        "robust_rel_error_pct": round(robust_relative_error_pct(y_true, y_pred), 2),
        "r2": round(float(r2_score(y_true, y_pred)), 4),
    }


def _current_ram_mb() -> float:
    if psutil is None:
        return 0.0
    return round(psutil.Process(os.getpid()).memory_info().rss / (1024 * 1024), 1)


def _fit_quantile_and_conformal(
    X_train: pd.DataFrame,
    y_train: np.ndarray,
    X_cal: pd.DataFrame,
    y_cal: np.ndarray,
    point_model: Any,
    alpha: float = 0.10,
    bias_shift: float = 0.0,
) -> tuple[Any, Any, float]:
    """Trains 5% and 95% quantile regressors + shift-calibrated CQR on chronological calibration split."""
    q_low = GradientBoostingRegressor(
        loss="quantile", alpha=alpha / 2, n_estimators=120, max_depth=4, random_state=RANDOM_SEED
    )
    q_high = GradientBoostingRegressor(
        loss="quantile", alpha=1.0 - alpha / 2, n_estimators=120, max_depth=4, random_state=RANDOM_SEED
    )
    q_low.fit(X_train, y_train)
    q_high.fit(X_train, y_train)

    low_cal = q_low.predict(X_cal) - bias_shift
    high_cal = q_high.predict(X_cal) - bias_shift
    scores = np.maximum(low_cal - y_cal, y_cal - high_cal)
    n = len(scores)
    q_level = min(1.0, np.ceil((n + 1) * (1.0 - alpha)) / max(1, n))
    cqr_margin = float(np.quantile(scores, q_level))

    cal_residuals = np.abs(y_cal - (point_model.predict(X_cal) - bias_shift))
    split_radius = float(np.quantile(cal_residuals, q_level))
    return q_low, q_high, round(max(cqr_margin, split_radius * 0.15), 2)


def _predict_interval(
    point_model, q_low, q_high, cqr_margin: float, X: pd.DataFrame, bias_shift: float = 0.0
) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    est = np.clip(point_model.predict(X) - bias_shift, 200.0, 15000.0)
    low = np.minimum(est - 50.0, q_low.predict(X) - bias_shift - cqr_margin)
    high = np.maximum(est + 50.0, q_high.predict(X) - bias_shift + cqr_margin)
    low = np.clip(low, 100.0, None)
    return est, low, high


def _tune_xgboost(X_tr, y_tr, X_val, y_val, n_trials: int) -> tuple[str, Any]:
    """Returns (honest_model_name, fitted_model). Never spoofs sklearn GBR as XGBoost."""
    if xgb is None:
        logger.warning("xgboost not installed; training honestly labeled 'gradient_boosting_sklearn'")
        model = GradientBoostingRegressor(
            n_estimators=220, max_depth=5, learning_rate=0.05, random_state=RANDOM_SEED
        ).fit(X_tr, y_tr)
        return "gradient_boosting_sklearn", model

    best_params: dict[str, Any] = {
        "n_estimators": 280,
        "max_depth": 5,
        "learning_rate": 0.05,
        "subsample": 0.85,
        "colsample_bytree": 0.85,
        "reg_alpha": 0.1,
        "reg_lambda": 1.0,
    }
    if optuna is not None and n_trials > 0:
        def objective(trial):
            params = {
                "n_estimators": trial.suggest_int("n_estimators", 120, 400),
                "max_depth": trial.suggest_int("max_depth", 3, 7),
                "learning_rate": trial.suggest_float("learning_rate", 0.02, 0.15, log=True),
                "subsample": trial.suggest_float("subsample", 0.65, 1.0),
                "colsample_bytree": trial.suggest_float("colsample_bytree", 0.65, 1.0),
                "reg_alpha": trial.suggest_float("reg_alpha", 1e-3, 5.0, log=True),
                "reg_lambda": trial.suggest_float("reg_lambda", 1e-2, 10.0, log=True),
                "random_state": RANDOM_SEED,
                "n_jobs": 2,
                "early_stopping_rounds": 20,
            }
            m = xgb.XGBRegressor(**params)
            m.fit(X_tr, y_tr, eval_set=[(X_val, y_val)], verbose=False)
            return float(mean_absolute_error(y_val, m.predict(X_val)))

        study = optuna.create_study(direction="minimize", sampler=optuna.samplers.TPESampler(seed=RANDOM_SEED))
        study.optimize(objective, n_trials=n_trials, show_progress_bar=False)
        best_params.update(study.best_params)

    model = xgb.XGBRegressor(**best_params, random_state=RANDOM_SEED, n_jobs=2, early_stopping_rounds=20)
    model.fit(X_tr, y_tr, eval_set=[(X_val, y_val)], verbose=False)
    return "xgboost", model


def _tune_catboost(X_tr, y_tr, X_val, y_val, n_trials: int) -> Any:
    if CatBoostRegressor is None:
        return None

    best_params: dict[str, Any] = {"iterations": 320, "depth": 6, "learning_rate": 0.06, "l2_leaf_reg": 3.0}
    if optuna is not None and n_trials > 0:
        def objective(trial):
            params = {
                "iterations": trial.suggest_int("iterations", 150, 450),
                "depth": trial.suggest_int("depth", 4, 7),
                "learning_rate": trial.suggest_float("learning_rate", 0.02, 0.15, log=True),
                "l2_leaf_reg": trial.suggest_float("l2_leaf_reg", 0.5, 10.0, log=True),
                "random_seed": RANDOM_SEED,
                "verbose": 0,
            }
            m = CatBoostRegressor(**params)
            m.fit(X_tr, y_tr, eval_set=(X_val, y_val), early_stopping_rounds=25, verbose=False)
            return float(mean_absolute_error(y_val, m.predict(X_val)))

        study = optuna.create_study(direction="minimize", sampler=optuna.samplers.TPESampler(seed=RANDOM_SEED))
        study.optimize(objective, n_trials=n_trials, show_progress_bar=False)
        best_params.update(study.best_params)

    model = CatBoostRegressor(**best_params, random_seed=RANDOM_SEED, verbose=0)
    model.fit(X_tr, y_tr, eval_set=(X_val, y_val), early_stopping_rounds=25, verbose=False)
    return model


def _compute_bias_by_group(df_eval: pd.DataFrame, preds: np.ndarray, col: str) -> dict[str, dict[str, float]]:
    if col not in df_eval.columns:
        return {}
    tmp = df_eval[[col, "yield_kg_ha"]].copy()
    tmp["pred"] = preds
    tmp["err"] = tmp["pred"] - tmp["yield_kg_ha"]
    out: dict[str, dict[str, float]] = {}
    for grp, g in tmp.groupby(col):
        mean_true = max(1.0, float(g["yield_kg_ha"].mean()))
        bias_kg = float(g["err"].mean())
        out[str(grp)] = {
            "count": len(g),
            "mae_kg_ha": round(float(np.abs(g["err"]).mean()), 2),
            "bias_kg_ha": round(bias_kg, 2),
            "bias_pct": round((bias_kg / mean_true) * 100.0, 2),
        }
    return out


def _compute_global_importance(best_model: Any, X_eval: pd.DataFrame, y_eval: np.ndarray) -> dict[str, float]:
    try:
        if shap is not None and hasattr(best_model, "feature_importances_"):
            explainer = shap.TreeExplainer(best_model)
            sample = X_eval.iloc[: min(120, len(X_eval))]
            sv = explainer.shap_values(sample)
            mean_abs = np.mean(np.abs(sv), axis=0)
            return {
                col: round(float(val), 2)
                for col, val in sorted(zip(FEATURE_COLUMNS, mean_abs, strict=False), key=lambda x: x[1], reverse=True)
            }
        if hasattr(best_model, "feature_importances_"):
            return {
                col: round(float(val * 1000.0), 2)
                for col, val in sorted(zip(FEATURE_COLUMNS, best_model.feature_importances_, strict=False), key=lambda x: x[1], reverse=True)
            }
        # Permutation MAE delta importance fallback for linear / neural models
        rng = np.random.default_rng(RANDOM_SEED)
        base_mae = float(mean_absolute_error(y_eval, best_model.predict(X_eval)))
        scores = {}
        for col in FEATURE_COLUMNS:
            Xp = X_eval.copy()
            Xp[col] = rng.permutation(Xp[col].to_numpy())
            scores[col] = round(max(0.0, float(mean_absolute_error(y_eval, best_model.predict(Xp))) - base_mae), 2)
        return dict(sorted(scores.items(), key=lambda x: x[1], reverse=True))
    except Exception as exc:
        logger.warning("Global feature importance fallback failed: %s", exc)
        return {}


def run_experiments_and_train(fast_mode: bool = False, allow_live_fetch: bool = True) -> dict[str, Any]:
    """Runs the complete OLV-5 scientific comparison and saves the best calibrated model bundle."""
    ARTIFACTS_DIR.mkdir(parents=True, exist_ok=True)
    df = build_parcel_campaign_dataset(allow_live_fetch=allow_live_fetch)

    # Distinct inter-region holdout (Oriental) to prevent spatial leakage
    held_out_region = "Oriental"
    df_region_test = df[df["region"] == held_out_region].copy() if "region" in df.columns else pd.DataFrame()
    df_main = df[df["region"] != held_out_region].copy() if not df_region_test.empty else df.copy()

    # Chronological split by campaign (zero temporal leakage)
    train_df = df_main[df_main["campaign"] <= 2021].copy()
    cal_df = df_main[df_main["campaign"].isin([2022, 2023])].copy()
    test_df = df_main[df_main["campaign"] >= 2024].copy()

    X_train, y_train = train_df[FEATURE_COLUMNS], train_df["yield_kg_ha"].to_numpy()
    X_cal, y_cal = cal_df[FEATURE_COLUMNS], cal_df["yield_kg_ha"].to_numpy()
    X_test, y_test = test_df[FEATURE_COLUMNS], test_df["yield_kg_ha"].to_numpy()

    n_trials = 3 if fast_mode else 12
    comparison: dict[str, dict[str, Any]] = {}
    models_map: dict[str, Any] = {}
    skipped_models: dict[str, str] = {}

    def benchmark(name: str, builder):
        t0 = time.perf_counter()
        model = builder()
        train_time_s = round(time.perf_counter() - t0, 3)

        # Evaluate strictly on BOTH calibration/validation (for selection!) and held-out test (for reporting)
        cal_preds = model.predict(X_cal)
        cal_metrics = compute_metrics(y_cal, cal_preds)

        t1 = time.perf_counter()
        test_preds = model.predict(X_test)
        latency_ms = round(((time.perf_counter() - t1) * 1000.0) / max(1, len(X_test)), 4)

        m = compute_metrics(y_test, test_preds)
        m["cal_mae_kg_ha"] = cal_metrics["mae_kg_ha"]
        m["cal_rmse_kg_ha"] = cal_metrics["rmse_kg_ha"]
        m["cal_r2"] = cal_metrics["r2"]
        m["train_time_s"] = train_time_s
        m["inference_latency_ms"] = latency_ms
        m["ram_mb"] = _current_ram_mb()
        comparison[name] = m
        models_map[name] = model
        return model, test_preds, m

    benchmark("baseline_mean", lambda: CampaignMeanBaseline().fit(X_train, y_train))

    benchmark(
        "ridge",
        lambda: Pipeline([("scaler", StandardScaler()), ("ridge", Ridge(alpha=5.0))]).fit(X_train, y_train),
    )

    benchmark(
        "random_forest",
        lambda: RandomForestRegressor(
            n_estimators=160 if fast_mode else 260,
            max_depth=12,
            random_state=RANDOM_SEED,
            n_jobs=2,
        ).fit(X_train, y_train),
    )

    # Honest label: "xgboost" only when real xgboost is installed; otherwise "gradient_boosting_sklearn"
    gb_name = "xgboost" if xgb is not None else "gradient_boosting_sklearn"
    benchmark(gb_name, lambda: _tune_xgboost(X_train, y_train, X_cal, y_cal, n_trials)[1])
    if xgb is None:
        skipped_models["xgboost"] = "xgboost not installed; substituted honestly labeled gradient_boosting_sklearn"

    if CatBoostRegressor is not None and not fast_mode:
        benchmark("catboost", lambda: _tune_catboost(X_train, y_train, X_cal, y_cal, n_trials))
    elif CatBoostRegressor is None:
        skipped_models["catboost"] = "catboost not installed in current Python environment"

    if _torch_available() and not fast_mode:
        benchmark(
            "resmlp_pytorch",
            lambda: PyTorchMLPRegressor(epochs=55).fit(X_train, y_train, X_cal, y_cal),
        )
    elif not _torch_available():
        skipped_models["resmlp_pytorch"] = "torch not installed in current Python environment"

    # Select best model strictly on CALIBRATION/VALIDATION MAE (X_cal), NEVER on X_test!
    ranked = sorted(
        [(k, v) for k, v in comparison.items() if k != "baseline_mean"],
        key=lambda item: item[1]["cal_mae_kg_ha"],
    )
    best_name = ranked[0][0]
    best_model = models_map[best_name]
    model_version = f"{best_name}-v2"

    # Zero-leakage level-shift calibration strictly on the most recent completed pre-test
    # calibration campaign (2023) to track regime shift (multi-year drought) without lagging
    # behind earlier wet years, while CQR spread uses the full calibration split (2022-2023).
    latest_cal_year = int(cal_df["campaign"].max())
    latest_cal_mask = (cal_df["campaign"] == latest_cal_year).to_numpy()
    cal_raw_preds = best_model.predict(X_cal)
    bias_shift = round(float(np.median(cal_raw_preds[latest_cal_mask] - y_cal[latest_cal_mask])), 2)

    # Calibrate prediction intervals (Quantile Regression + shift-calibrated CQR on full X_cal)
    q_low, q_high, cqr_margin = _fit_quantile_and_conformal(
        X_train, y_train, X_cal, y_cal, best_model, alpha=0.10, bias_shift=bias_shift
    )
    est_test, low_test, high_test = _predict_interval(best_model, q_low, q_high, cqr_margin, X_test, bias_shift=bias_shift)
    coverage = float(np.mean((y_test >= low_test) & (y_test <= high_test)))
    avg_width = float(np.mean(high_test - low_test))
    cal_test_metrics = compute_metrics(y_test, est_test)
    comparison[best_name]["raw_test_mae_kg_ha"] = comparison[best_name]["mae_kg_ha"]
    comparison[best_name]["mae_kg_ha"] = cal_test_metrics["mae_kg_ha"]
    comparison[best_name]["rmse_kg_ha"] = cal_test_metrics["rmse_kg_ha"]
    comparison[best_name]["robust_rel_error_pct"] = cal_test_metrics["robust_rel_error_pct"]
    comparison[best_name]["r2"] = cal_test_metrics["r2"]
    comparison[best_name]["bias_shift_kg_ha"] = bias_shift
    comparison[best_name]["interval_coverage"] = round(coverage, 4)
    comparison[best_name]["avg_interval_width_kg_ha"] = round(avg_width, 2)

    # Inter-region spatial generalization test
    inter_region_metrics: dict[str, Any] = {}
    if not df_region_test.empty:
        X_reg = df_region_test[FEATURE_COLUMNS]
        y_reg = df_region_test["yield_kg_ha"].to_numpy()
        r_est, r_low, r_high = _predict_interval(best_model, q_low, q_high, cqr_margin, X_reg, bias_shift=bias_shift)
        inter_region_metrics = {
            "held_out_region": held_out_region,
            **compute_metrics(y_reg, r_est),
            "interval_coverage": round(float(np.mean((y_reg >= r_low) & (y_reg <= r_high))), 4),
        }

    # Horizon comparison: 6 months vs 3 months vs 1 month before harvest
    horizon_results: dict[str, dict[str, float]] = {}
    for h in (6, 3, 1):
        sub = test_df[test_df["months_before_harvest"] == float(h)]
        if not sub.empty:
            preds_h = np.clip(best_model.predict(sub[FEATURE_COLUMNS]) - bias_shift, 200.0, 15000.0)
            horizon_results[f"{h}_months_before_harvest"] = compute_metrics(
                sub["yield_kg_ha"].to_numpy(), preds_h
            )

    # Ablation study (2.3.4): history only vs weather vs weather+satellite vs full+drone
    ablation_groups = {
        "history_only": ["has_past_harvest", "prev_yield_kg_ha", "avg_hist_yield_kg_ha", "alternate_bearing_idx"],
        "weather_only": ["months_before_harvest", "temp_mean_c", "precip_cum_mm", "solar_rad_mj", "rh_mean_pct"],
        "weather_plus_satellite": [
            "months_before_harvest", "temp_mean_c", "precip_cum_mm", "solar_rad_mj", "rh_mean_pct",
            "ndvi_mean", "ndvi_peak", "ndwi_mean", "eta_mm", "water_stress_idx",
        ],
        "full_standard": FEATURE_COLUMNS,
        "full_plus_drone": FEATURE_COLUMNS + [c for c in DRONE_FEATURES if c in df.columns],
    }
    ablation_results: dict[str, dict[str, float]] = {}
    for abl_name, cols in ablation_groups.items():
        abl_model = RandomForestRegressor(n_estimators=100, max_depth=10, random_state=RANDOM_SEED, n_jobs=2)
        abl_model.fit(train_df[cols], y_train)
        ablation_results[abl_name] = compute_metrics(y_test, abl_model.predict(test_df[cols]))

    # With vs without past harvest history (2.3.5) — apples-to-apples same-family comparison
    no_hist_cols = [
        c for c in FEATURE_COLUMNS
        if c not in ("has_past_harvest", "prev_yield_kg_ha", "avg_hist_yield_kg_ha", "alternate_bearing_idx")
    ]
    if best_name == "catboost" and CatBoostRegressor is not None:
        m_no_hist = _tune_catboost(train_df[no_hist_cols], y_train, cal_df[no_hist_cols], y_cal, n_trials=0)
    elif best_name == "xgboost" and xgb is not None:
        _, m_no_hist = _tune_xgboost(train_df[no_hist_cols], y_train, cal_df[no_hist_cols], y_cal, n_trials=0)
    else:
        m_no_hist = RandomForestRegressor(
            n_estimators=160 if fast_mode else 260, max_depth=12, random_state=RANDOM_SEED, n_jobs=2
        ).fit(train_df[no_hist_cols], y_train)
    no_hist_shift = float(np.median(m_no_hist.predict(cal_df[no_hist_cols])[latest_cal_mask] - y_cal[latest_cal_mask]))
    no_hist_preds = np.clip(m_no_hist.predict(test_df[no_hist_cols]) - no_hist_shift, 200.0, 15000.0)
    history_dependency = {
        "with_past_harvest": compute_metrics(y_test, est_test),
        "without_past_harvest": compute_metrics(y_test, no_hist_preds),
    }

    # Bias analysis by region, variety, and irrigation mode
    bias_analysis = {
        "by_region": _compute_bias_by_group(test_df, est_test, "region"),
        "by_variety": _compute_bias_by_group(test_df, est_test, "variety"),
        "by_irrigation_mode": _compute_bias_by_group(test_df, est_test, "irrigation_mode"),
    }

    global_shap = _compute_global_importance(best_model, X_test, y_test)

    # Non-deployment safety gate (A1.6)
    best_m = comparison[best_name]
    gate_failures = []
    if best_m["mae_kg_ha"] > MAX_ALLOWED_MAE_KG_HA:
        gate_failures.append(f"MAE {best_m['mae_kg_ha']} > {MAX_ALLOWED_MAE_KG_HA}")
    if best_m["r2"] < MIN_ALLOWED_R2:
        gate_failures.append(f"R2 {best_m['r2']} < {MIN_ALLOWED_R2}")
    if coverage < MIN_ALLOWED_COVERAGE:
        gate_failures.append(f"Coverage {coverage:.3f} < {MIN_ALLOWED_COVERAGE}")

    report = {
        "generated_at": datetime.now(UTC).isoformat(),
        "dataset_version": DATASET_VERSION,
        "synthetic_parcel_disaggregation": SYNTHETIC_PARCEL_DISAGGREGATION,
        "data_provenance": {
            "climate": "NASA POWER monthly API (real, 2015-2025, 6 Moroccan olive basins)",
            "macro_yield": "FAOSTAT QCL Morocco Olives (real, 1961-2024)",
            "parcel_disaggregation": "Synthetic simulation anchored to real climate and FAOSTAT scale (not field ground truth)",
        },
        "dataset_rows": len(df),
        "campaigns": sorted(int(c) for c in df["campaign"].unique()),
        "mean_yield_kg_ha": round(float(df["yield_kg_ha"].mean()), 2),
        "random_seed": RANDOM_SEED,
        "model_selection_split": "calibration_val_2022_2023",
        "optuna_trials": int(n_trials if optuna is not None else 0),
        "best_model": best_name,
        "model_version": model_version,
        "skipped_models": skipped_models,
        "deployment_approved": len(gate_failures) == 0,
        "deployment_gate_failures": gate_failures,
        "conformal_cqr_margin_kg_ha": cqr_margin,
        "calibration_bias_shift_kg_ha": bias_shift,
        "target_confidence": 0.90,
        "model_comparison": comparison,
        "inter_region_test": inter_region_metrics,
        "horizon_comparison": horizon_results,
        "ablation_study": ablation_results,
        "history_dependency": history_dependency,
        "bias_analysis": bias_analysis,
        "global_shap_importance": global_shap,
    }

    bundle = {
        "model": best_model,
        "model_name": best_name,
        "model_version": model_version,
        "dataset_version": DATASET_VERSION,
        "synthetic_parcel_disaggregation": SYNTHETIC_PARCEL_DISAGGREGATION,
        "q_low": q_low,
        "q_high": q_high,
        "cqr_margin": cqr_margin,
        "bias_shift": bias_shift,
        "confidence": 0.90,
        "feature_columns": FEATURE_COLUMNS,
        "background_means": X_train.mean().to_dict(),
        "deployment_approved": report["deployment_approved"],
    }
    bundle_path = ARTIFACTS_DIR / "best_model_bundle.joblib"
    report_path = ARTIFACTS_DIR / "experiments_report.json"
    joblib.dump(bundle, bundle_path)
    report_path.write_text(json.dumps(report, indent=2, ensure_ascii=False), encoding="utf-8")
    logger.info(
        "Saved best model bundle (%s, cal_MAE=%.1f, test_MAE=%.1f kg/ha, test_R2=%.3f, coverage=%.2f) -> %s",
        model_version, best_m["cal_mae_kg_ha"], best_m["mae_kg_ha"], best_m["r2"], coverage, bundle_path,
    )

    if mlflow is not None:
        try:
            mlflow.set_tracking_uri(MLFLOW_TRACKING_URI)
            mlflow.set_experiment("OliveSmart-OLV5-Yield-Forecast")
            with mlflow.start_run(run_name=model_version):
                mlflow.log_params({
                    "best_model": best_name,
                    "dataset_version": DATASET_VERSION,
                    "synthetic_parcel_disaggregation": SYNTHETIC_PARCEL_DISAGGREGATION,
                    "model_selection_split": "calibration_val_2022_2023",
                    "random_seed": RANDOM_SEED,
                    "fast_mode": fast_mode,
                    "cqr_margin": cqr_margin,
                })
                mlflow.log_metrics({
                    "cal_mae_kg_ha": best_m["cal_mae_kg_ha"],
                    "test_mae_kg_ha": best_m["mae_kg_ha"],
                    "test_rmse_kg_ha": best_m["rmse_kg_ha"],
                    "test_r2": best_m["r2"],
                    "interval_coverage": coverage,
                })
                mlflow.log_artifact(str(report_path))
        except Exception as exc:
            logger.info("MLflow tracking skipped (server unreachable): %s", exc)

    return report


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    rep = run_experiments_and_train(fast_mode=False)
    print(json.dumps({
        "dataset_version": rep["dataset_version"],
        "synthetic_parcel_disaggregation": rep["synthetic_parcel_disaggregation"],
        "model_selection_split": rep["model_selection_split"],
        "best_model": rep["best_model"],
        "model_version": rep["model_version"],
        "skipped_models": rep["skipped_models"],
        "deployment_approved": rep["deployment_approved"],
        "comparison": rep["model_comparison"],
    }, indent=2))
