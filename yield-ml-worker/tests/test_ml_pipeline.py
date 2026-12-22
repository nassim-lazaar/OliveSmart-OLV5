import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from data_pipeline import build_parcel_campaign_dataset
from inference import YieldInferenceEngine
from train_pipeline import run_experiments_and_train


def test_dataset_anti_leakage_and_horizons():
    df = build_parcel_campaign_dataset(n_parcels=18, campaigns=(2020, 2021, 2022, 2023, 2024), allow_live_fetch=False)
    assert len(df) == 18 * 5 * 3
    assert set(df["months_before_harvest"].unique()) == {6.0, 3.0, 1.0}
    assert (df["yield_kg_ha"] >= 450.0).all()
    assert (df["forecast_date"] < df["campaign"].astype(str) + "-11-15").all()


def test_training_conformal_intervals_and_shap():
    report = run_experiments_and_train(fast_mode=True, allow_live_fetch=False)
    assert report["best_model"] in report["model_comparison"]
    assert "6_months_before_harvest" in report["horizon_comparison"]
    assert "history_only" in report["ablation_study"]
    assert "full_plus_drone" in report["ablation_study"]
    assert "by_region" in report["bias_analysis"]

    engine = YieldInferenceEngine()
    res = engine.predict({
        "months_before_harvest": 3.0,
        "area_ha": 12.5,
        "age_years": 18.0,
        "tree_count": 3125.0,
        "tree_density": 250.0,
        "irrigation_encoded": 3.0,
        "variety_encoded": 1.0,
        "temp_mean_c": 20.4,
        "precip_cum_mm": 310.0,
        "ndvi_mean": 0.56,
        "eta_mm": 380.0,
        "water_stress_idx": 0.28,
    })
    assert res["lowerKgHa"] <= res["estimateKgHa"] <= res["upperKgHa"]
    assert len(res["explanations"]) > 0
