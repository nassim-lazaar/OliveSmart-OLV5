"""
Production Inference Engine for OliveSmart [OLV-5]:
Loads the calibrated bundle (point regressor + quantile regressors + conformal margin),
computes prediction intervals, and generates per-parcel SHAP explanations.
"""

from __future__ import annotations

import json
import logging
import time
from pathlib import Path
from typing import Any

import joblib
import numpy as np
import pandas as pd

from config import ARTIFACTS_DIR, DATASET_VERSION
from train_pipeline import run_experiments_and_train

logger = logging.getLogger("olivesmart.inference")

try:
    import shap
except ImportError:
    shap = None


class YieldInferenceEngine:
    def __init__(self) -> None:
        self.bundle: dict[str, Any] | None = None
        self.explainer: Any = None
        self.ensure_loaded()

    def ensure_loaded(self) -> None:
        bundle_path = ARTIFACTS_DIR / "best_model_bundle.joblib"
        if not bundle_path.exists():
            logger.info("No trained bundle found; running fast bootstrap training...")
            run_experiments_and_train(fast_mode=True, allow_live_fetch=True)
        self.reload()

    def reload(self) -> None:
        bundle_path = ARTIFACTS_DIR / "best_model_bundle.joblib"
        self.bundle = joblib.load(bundle_path)
        self.explainer = None
        model = self.bundle["model"]
        if shap is not None and hasattr(model, "feature_importances_"):
            try:
                self.explainer = shap.TreeExplainer(model)
            except Exception as exc:
                logger.warning("Could not initialize SHAP TreeExplainer: %s", exc)
        logger.info("Loaded inference model bundle: %s (dataset=%s)",
                    self.bundle.get("model_version"), self.bundle.get("dataset_version"))

    def predict(self, features: dict[str, float], requested_model_version: str | None = None) -> dict[str, Any]:
        t0 = time.perf_counter()
        if self.bundle is None:
            self.ensure_loaded()

        cols: list[str] = self.bundle["feature_columns"]
        means: dict[str, float] = self.bundle.get("background_means", {})
        row = {col: float(features.get(col, means.get(col, 0.0))) for col in cols}
        X = pd.DataFrame([row], columns=cols)

        model = self.bundle["model"]
        q_low = self.bundle["q_low"]
        q_high = self.bundle["q_high"]
        cqr_margin = float(self.bundle["cqr_margin"])
        bias_shift = float(self.bundle.get("bias_shift", 0.0))

        est = float(np.clip(model.predict(X)[0] - bias_shift, 200.0, 15000.0))
        low = float(np.clip(min(est - 60.0, float(q_low.predict(X)[0]) - bias_shift - cqr_margin), 100.0, est))
        high = float(max(est + 60.0, float(q_high.predict(X)[0]) - bias_shift + cqr_margin))

        explanations = self._compute_shap(X, cols, means, est)
        duration_ms = round((time.perf_counter() - t0) * 1000.0)

        return {
            "estimateKgHa": round(est, 2),
            "lowerKgHa": round(low, 2),
            "upperKgHa": round(high, 2),
            "confidence": float(self.bundle.get("confidence", 0.90)),
            "explanations": explanations,
            "modelVersion": self.bundle.get("model_version", requested_model_version or "catboost-v2"),
            "datasetVersion": self.bundle.get("dataset_version", DATASET_VERSION),
            "durationMs": max(1, duration_ms),
            "metrics": {
                "cqr_margin_kg_ha": cqr_margin,
                "bias_shift_kg_ha": bias_shift,
                "interval_width_kg_ha": round(high - low, 2),
                "deployment_approved": bool(self.bundle.get("deployment_approved", True)),
                "synthetic_parcel_disaggregation": bool(self.bundle.get("synthetic_parcel_disaggregation", True)),
            },
        }

    def _compute_shap(
        self,
        X: pd.DataFrame,
        cols: list[str],
        means: dict[str, float],
        est: float,
    ) -> list[dict[str, Any]]:
        if self.explainer is not None:
            try:
                sv = np.asarray(self.explainer.shap_values(X)).reshape(-1)
                pairs = sorted(zip(cols, sv, strict=False), key=lambda p: abs(p[1]), reverse=True)[:10]
                return [{"featureName": k, "shapValue": round(float(v), 2)} for k, v in pairs]
            except Exception as exc:
                logger.warning("SHAP computation failed (%s); using feature perturbation fallback", exc)

        # Deterministic single-feature perturbation fallback
        model = self.bundle["model"]
        contribs = []
        for col in cols:
            X_pert = X.copy()
            X_pert[col] = means.get(col, 0.0)
            delta = est - float(model.predict(X_pert)[0])
            contribs.append((col, delta))
        contribs.sort(key=lambda p: abs(p[1]), reverse=True)
        return [{"featureName": k, "shapValue": round(float(v), 2)} for k, v in contribs[:10]]

    def get_experiments_report(self) -> dict[str, Any]:
        report_path: Path = ARTIFACTS_DIR / "experiments_report.json"
        if not report_path.exists():
            return run_experiments_and_train(fast_mode=True, allow_live_fetch=True)
        return json.loads(report_path.read_text(encoding="utf-8"))
