"""
Data pipeline for OliveSmart [OLV-5]:
  1. Loads real official Morocco olive yield series from FAOSTAT QCL
     (`data/raw/faostat_morocco_olives.csv` or `data/processed/faostat_morocco_olives.csv`,
     or fetches live from `QCL_URL` when missing).
  2. Uses 100% REAL monthly agro-climate variables from NASA POWER (`POWER_URL`, 2015-2025)
     for Morocco's 6 olive basins — strict validation enforces non-zero inter-annual variance
     (NO sine-wave synthetic climate fallback).
  3. Loads local Moroccan parcel-campaign CSV from `data/raw/` (excluding `faostat_*.csv`)
     if supplied; otherwise constructs a FAOSTAT + real-NASA-POWER anchored Moroccan
     parcel x campaign simulation (`synthetic_parcel_disaggregation=True`) calibrated to
     realistic Moroccan olive yield scale (~1,584 kg/ha national reference: rainfed ~800-1,800,
     drip ~2,400-5,200 kg/ha) across 6 regions, 4 varieties, 4 irrigation modes, and
     3 pre-harvest horizons (6m / 3m / 1m) with strict anti-leakage cutoff (`< forecast_date`).
"""

from __future__ import annotations

import calendar
import io
import logging
import zipfile

import numpy as np
import pandas as pd
import requests

from config import (
    DATA_PROCESSED_DIR,
    DATA_RAW_DIR,
    POWER_URL,
    QCL_URL,
    RANDOM_SEED,
)

logger = logging.getLogger("olivesmart.data")

MOROCCO_REGIONS = [
    {"region": "Marrakech-Safi", "lat": 31.63, "lon": -7.98, "yield_factor": 1.04},
    {"region": "Fes-Meknes", "lat": 33.89, "lon": -5.55, "yield_factor": 1.12},
    {"region": "Beni Mellal-Khenifra", "lat": 32.34, "lon": -6.35, "yield_factor": 1.08},
    {"region": "Tanger-Tetouan-Al Hoceima", "lat": 35.17, "lon": -5.27, "yield_factor": 0.90},
    {"region": "Oriental", "lat": 34.68, "lon": -1.91, "yield_factor": 0.86},
    {"region": "Souss-Massa", "lat": 30.43, "lon": -9.60, "yield_factor": 0.94},
]

VARIETIES = [
    ("Picholine Marocaine", 1.0, 1.00),
    ("Haouzia", 2.0, 1.06),
    ("Menara", 3.0, 1.10),
    ("Arbequina", 4.0, 1.18),
]

# Calibrated to Moroccan olive sector (~1,584 kg/ha national ref: rainfed ~800-1,800, drip ~2,400-5,200 kg/ha)
IRRIGATION_MODES = [
    ("RAINFED", 0.0, 0.78),
    ("SURFACE", 1.0, 1.05),
    ("MIXED", 2.0, 1.38),
    ("DRIP", 3.0, 1.92),
]

# Realistic Moroccan irrigation mix across simulated parcels (predominantly traditional/rainfed)
IRRIGATION_MIX_PROBS = [0.62, 0.16, 0.10, 0.12]


def _validate_nasa_power_df(df: pd.DataFrame) -> None:
    """Strictly verifies real NASA POWER schema and non-zero inter-annual variance."""
    required = {"region", "year", "month", "t2m", "precip_mm", "solar_mj", "rh_pct"}
    missing = required - set(df.columns)
    if missing:
        raise ValueError(f"NASA POWER CSV missing required columns: {sorted(missing)}")
    if df.empty:
        raise ValueError("NASA POWER CSV is empty")
    for reg_name, g in df.groupby("region"):
        if g["year"].nunique() < 2:
            raise ValueError(f"NASA POWER region '{reg_name}' has fewer than 2 years of data")
        for col in ("t2m", "precip_mm", "solar_mj", "rh_pct"):
            if float(g[col].std()) <= 0.0:
                raise ValueError(f"NASA POWER region '{reg_name}' variable '{col}' has zero variance")
            # Ensure inter-annual variance exists (rules out identical sine-wave cycles across years)
            annual_means_std = float(g.groupby("year")[col].mean().std())
            if annual_means_std <= 0.0:
                raise ValueError(
                    f"NASA POWER region '{reg_name}' variable '{col}' has zero inter-annual variance "
                    "(synthetic repeating seasonal curve detected)"
                )


def fetch_faostat_morocco_olives(force_refresh: bool = False) -> pd.DataFrame:
    """Loads real Morocco Olives Yield series from data/raw or data/processed, or fetches from FAOSTAT QCL."""
    DATA_RAW_DIR.mkdir(parents=True, exist_ok=True)
    DATA_PROCESSED_DIR.mkdir(parents=True, exist_ok=True)
    raw_cache = DATA_RAW_DIR / "faostat_morocco_olives.csv"
    proc_cache = DATA_PROCESSED_DIR / "faostat_morocco_olives.csv"

    if not force_refresh:
        for candidate in (raw_cache, proc_cache):
            if candidate.exists():
                df = pd.read_csv(candidate)
                if not df.empty:
                    logger.info("Loaded real FAOSTAT Morocco olives data (%d rows) from %s", len(df), candidate)
                    return df

    logger.info("Downloading FAOSTAT QCL dataset from %s ...", QCL_URL)
    resp = requests.get(QCL_URL, timeout=60, stream=True)
    resp.raise_for_status()
    buf = io.BytesIO(resp.content)
    with zipfile.ZipFile(buf) as zf:
        csv_names = [n for n in zf.namelist() if n.lower().endswith(".csv") and "flags" not in n.lower()]
        if not csv_names:
            raise ValueError("No CSV found in FAOSTAT QCL archive")
        chunks = []
        with zf.open(csv_names[0]) as f:
            for chunk in pd.read_csv(f, chunksize=100_000, low_memory=False):
                mask = (
                    chunk["Area"].astype(str).str.contains("Morocco", case=False, na=False)
                    & chunk["Item"].astype(str).str.fullmatch("Olives", case=False, na=False)
                )
                filtered = chunk.loc[mask]
                if not filtered.empty:
                    chunks.append(filtered)
        if not chunks:
            raise RuntimeError("No Morocco Olives rows found in FAOSTAT QCL archive")
        df = pd.concat(chunks, ignore_index=True)
        df.to_csv(raw_cache, index=False)
        df.to_csv(proc_cache, index=False)
        logger.info("Saved %d FAOSTAT Morocco Olives rows to %s", len(df), raw_cache)
        return df


def _faostat_yield_series_kg_ha(faostat_df: pd.DataFrame) -> dict[int, float]:
    """Extracts Morocco annual olive yields (kg/ha) from FAOSTAT DataFrame."""
    if faostat_df.empty:
        return {}
    if "yield_kg_ha" in faostat_df.columns:
        sub = faostat_df.copy()
        sub["Year"] = pd.to_numeric(sub["Year"], errors="coerce")
        sub["yield_kg_ha"] = pd.to_numeric(sub["yield_kg_ha"], errors="coerce")
        sub = sub.dropna(subset=["Year", "yield_kg_ha"])
        return {int(r["Year"]): float(r["yield_kg_ha"]) for _, r in sub.iterrows()}
    if "Element" in faostat_df.columns and "Value" in faostat_df.columns:
        sub = faostat_df[faostat_df["Element"].astype(str).str.contains("Yield", case=False, na=False)].copy()
        sub["Year"] = pd.to_numeric(sub["Year"], errors="coerce")
        sub["Value"] = pd.to_numeric(sub["Value"], errors="coerce")
        sub = sub.dropna(subset=["Year", "Value"])
        unit = str(sub["Unit"].iloc[0]).lower() if "Unit" in sub.columns and not sub.empty else "hg/ha"
        scale = 0.1 if "hg/ha" in unit else (1000.0 if "t/ha" in unit else 1.0)
        return {int(r["Year"]): float(r["Value"]) * scale for _, r in sub.iterrows()}
    return {}


def _faostat_yield_index(faostat_df: pd.DataFrame) -> dict[int, float]:
    """Converts real FAOSTAT Morocco olive yields into an annual multiplicative macro index."""
    series = _faostat_yield_series_kg_ha(faostat_df)
    if not series:
        return {}
    recent = [v for y, v in series.items() if y >= 2010]
    mean_val = float(np.mean(recent)) if recent else float(np.mean(list(series.values())))
    return {y: v / max(1.0, mean_val) for y, v in series.items()}


def fetch_nasa_power_regional_monthly(
    start_year: int = 2015,
    end_year: int = 2025,
    force_refresh: bool = False,
    allow_live_fetch: bool = True,
) -> pd.DataFrame:
    """Fetches/loads 100% REAL NASA POWER monthly agro-climate series per Moroccan olive basin.

    NO sine-wave fallback is used: raises RuntimeError if live fetch fails and no valid
    cached real dataset is present.
    """
    DATA_PROCESSED_DIR.mkdir(parents=True, exist_ok=True)
    cache_path = DATA_PROCESSED_DIR / "nasa_power_morocco_monthly.csv"

    if cache_path.exists() and not force_refresh:
        df = pd.read_csv(cache_path)
        _validate_nasa_power_df(df)
        logger.info("Loaded verified real NASA POWER monthly climate (%d rows) from %s", len(df), cache_path)
        return df

    if not allow_live_fetch:
        raise RuntimeError(
            f"Real NASA POWER cache missing at {cache_path} and allow_live_fetch=False. "
            "Synthetic sine-wave fallback has been disabled."
        )

    records: list[dict] = []
    for reg in MOROCCO_REGIONS:
        params = {
            "parameters": "T2M,PRECTOTCORR,ALLSKY_SFC_SW_DWN,RH2M",
            "community": "AG",
            "longitude": reg["lon"],
            "latitude": reg["lat"],
            "start": start_year,
            "end": end_year,
            "format": "JSON",
        }
        resp = requests.get(POWER_URL, params=params, timeout=30)
        resp.raise_for_status()
        param_data = resp.json().get("properties", {}).get("parameter", {})
        t2m = param_data.get("T2M", {})
        prec = param_data.get("PRECTOTCORR", {})
        sol = param_data.get("ALLSKY_SFC_SW_DWN", {})
        rh = param_data.get("RH2M", {})
        for ym_str in sorted(t2m.keys()):
            if not (ym_str.isdigit() and len(ym_str) == 6):
                continue
            year, month = int(ym_str[:4]), int(ym_str[4:])
            if not (1 <= month <= 12):
                continue
            t_val = float(t2m.get(ym_str, -999.0))
            p_val = float(prec.get(ym_str, -999.0))
            s_val = float(sol.get(ym_str, -999.0))
            r_val = float(rh.get(ym_str, -999.0))
            if min(t_val, p_val, s_val, r_val) < -900.0:
                continue
            days_in_month = calendar.monthrange(year, month)[1]
            records.append({
                "region": reg["region"],
                "year": year,
                "month": month,
                "t2m": round(t_val, 2),
                "precip_mm": round(max(0.0, p_val) * days_in_month, 2),
                "solar_mj": round(max(0.0, s_val), 2),
                "rh_pct": round(max(0.0, min(100.0, r_val)), 2),
            })
        logger.info("Fetched live NASA POWER monthly data for %s", reg["region"])

    df = pd.DataFrame(records).sort_values(["region", "year", "month"]).reset_index(drop=True)
    _validate_nasa_power_df(df)
    df.to_csv(cache_path, index=False)
    logger.info("Saved verified real NASA POWER climate (%d rows) -> %s", len(df), cache_path)
    return df


def build_parcel_campaign_dataset(
    n_parcels: int = 90,
    campaigns: tuple[int, ...] = (2017, 2018, 2019, 2020, 2021, 2022, 2023, 2024, 2025),
    horizons: tuple[int, ...] = (6, 3, 1),
    allow_live_fetch: bool = True,
) -> pd.DataFrame:
    """
    Loads local parcel-level Collecte Maroc CSV from data/raw/ if present (excluding
    `faostat_*.csv`); otherwise constructs a Moroccan parcel x campaign x horizon
    simulation (`synthetic_parcel_disaggregation=True`) anchored to REAL FAOSTAT Morocco
    yields and REAL NASA POWER regional monthly climate (strict `< forecast_date` anti-leakage).
    """
    DATA_RAW_DIR.mkdir(parents=True, exist_ok=True)
    DATA_PROCESSED_DIR.mkdir(parents=True, exist_ok=True)

    # Auto-detect user-supplied parcel-level Moroccan dataset in data/raw/
    raw_csvs = sorted(
        p for p in DATA_RAW_DIR.glob("*.csv") if not p.name.lower().startswith("faostat_")
    )
    if raw_csvs:
        logger.info("Detected local parcel dataset: %s", raw_csvs[0])
        df = pd.read_csv(raw_csvs[0])
        if "yield_kg_ha" in df.columns:
            return df
        logger.warning("Local CSV %s missing 'yield_kg_ha' column; using FAOSTAT + POWER builder", raw_csvs[0])

    out_path = DATA_PROCESSED_DIR / "parcel_campaign_dataset.csv"
    try:
        faostat_df = fetch_faostat_morocco_olives(force_refresh=False)
    except Exception as exc:
        if allow_live_fetch:
            raise
        logger.warning("FAOSTAT local CSV unavailable offline (%s); using neutral macro index 1.0", exc)
        faostat_df = pd.DataFrame()
    fao_index = _faostat_yield_index(faostat_df)
    last_fao_year = max(fao_index.keys()) if fao_index else None
    last_fao_idx = float(fao_index[last_fao_year]) if last_fao_year is not None else 1.0

    power_df = fetch_nasa_power_regional_monthly(
        start_year=min(campaigns) - 2,
        end_year=max(campaigns),
        force_refresh=False,
        allow_live_fetch=allow_live_fetch,
    )

    rng = np.random.default_rng(RANDOM_SEED)

    # Create static Moroccan olive parcels across all 6 basins with realistic irrigation mix
    parcels = []
    for i in range(n_parcels):
        reg = MOROCCO_REGIONS[i % len(MOROCCO_REGIONS)]
        variety_name, variety_enc, variety_mult = VARIETIES[i % len(VARIETIES)]
        irr_idx = int(rng.choice(len(IRRIGATION_MODES), p=IRRIGATION_MIX_PROBS))
        irr_name, irr_enc, irr_mult = IRRIGATION_MODES[irr_idx]
        area_ha = round(float(rng.uniform(3.0, 25.0)), 2)
        age_years = int(rng.integers(6, 45))
        density = float(rng.uniform(180, 380) if irr_name in ("DRIP", "MIXED") else rng.uniform(90, 190))
        tree_count = round(area_ha * density)
        parcels.append({
            "parcel_id": f"MA-OLV-{i + 1:04d}",
            "region": reg["region"],
            "region_factor": reg["yield_factor"],
            "latitude": round(reg["lat"] + float(rng.uniform(-0.25, 0.25)), 4),
            "longitude": round(reg["lon"] + float(rng.uniform(-0.25, 0.25)), 4),
            "area_ha": area_ha,
            "base_age": age_years,
            "tree_count": tree_count,
            "tree_density": round(density, 2),
            "variety": variety_name,
            "variety_encoded": variety_enc,
            "variety_mult": variety_mult,
            "irrigation_mode": irr_name,
            "irrigation_encoded": irr_enc,
            "irr_mult": irr_mult,
            "parcel_soil_quality": float(np.clip(rng.normal(1.0, 0.09), 0.78, 1.24)),
            "alt_phase": int(rng.integers(0, 2)),
        })

    # Pre-index real NASA POWER climate by (region, year, month)
    climate_lookup: dict[tuple[str, int, int], tuple[float, float, float, float]] = {}
    for _, r in power_df.iterrows():
        climate_lookup[(r["region"], int(r["year"]), int(r["month"]))] = (
            float(r["t2m"]), float(r["precip_mm"]), float(r["solar_mj"]), float(r["rh_pct"])
        )

    def aggregate_climate_strictly_before(region: str, campaign: int, cutoff_month: int) -> tuple[float, float, float, float]:
        # Agro-campaign runs Oct(campaign-1) .. month(cutoff_month - 1) strictly < forecast_date
        months_window = [(campaign - 1, m) for m in (10, 11, 12)] + [(campaign, m) for m in range(1, cutoff_month)]
        ts, ps, ss, rhs = [], [], [], []
        for y, m in months_window:
            vals = climate_lookup.get((region, y, m))
            if vals:
                ts.append(vals[0])
                ps.append(vals[1])
                ss.append(vals[2])
                rhs.append(vals[3])
        if not ts:
            raise RuntimeError(f"Missing real NASA POWER months for {region} campaign={campaign} cutoff={cutoff_month}")
        return float(np.mean(ts)), float(np.sum(ps)), float(np.mean(ss)), float(np.mean(rhs))

    rows: list[dict] = []
    parcel_history: dict[str, list[float]] = {p["parcel_id"]: [] for p in parcels}

    for camp_idx, campaign in enumerate(campaigns):
        # For campaigns beyond the latest published FAOSTAT release (e.g., 2025), carry forward
        # the last published macro index instead of snapping back to 1.0 (zero future leakage).
        macro_idx = float(fao_index[campaign]) if campaign in fao_index else (
            last_fao_idx if (last_fao_year is not None and campaign > last_fao_year) else 1.0
        )
        for p in parcels:
            age_now = p["base_age"] + camp_idx
            age_curve = 1.0 - 0.004 * abs(age_now - 22)

            # Full-season (Oct t-1 .. Oct t) REAL climate drives the ground-truth harvest outcome
            t_full, p_full, _sol_full, rh_full = aggregate_climate_strictly_before(p["region"], campaign, 11)
            irr_supply = {"DRIP": 340.0, "MIXED": 230.0, "SURFACE": 180.0, "RAINFED": 0.0}[p["irrigation_mode"]]
            water_avail = p_full * 0.78 + irr_supply * 0.85
            et_pot = 470.0 + (t_full - 16.0) * 22.0
            water_stress_full = float(np.clip(1.0 - water_avail / max(1.0, et_pot), 0.0, 1.0))

            # Alternate bearing (alternance): ON year vs OFF year
            is_on_year = ((campaign + p["alt_phase"]) % 2) == 0
            alt_factor = 1.15 if is_on_year else 0.85

            # Canopy/NDVI proxy response to irrigation & real water stress
            ndvi_true = float(np.clip(0.36 + 0.14 * (p["irrigation_encoded"] / 3.0) + 0.18 * (1.0 - water_stress_full) + rng.normal(0, 0.028), 0.20, 0.85))
            disease_true = float(np.clip(((rh_full - 45.0) / 55.0) * (1.0 if 14 <= t_full <= 24 else 0.5) + rng.normal(0, 0.045), 0.0, 1.0))

            # Drone fruit-load & canopy volume (additional signal for ablation study)
            drone_canopy = float(np.clip(11.0 + 0.30 * age_now + 6.0 * ndvi_true + rng.normal(0, 1.1), 5.0, 42.0))
            drone_fruit_load = float(np.clip(0.55 * alt_factor + 0.45 * ndvi_true - 0.25 * water_stress_full + rng.normal(0, 0.055), 0.1, 1.5))

            # Realistic Moroccan olive yield scale (~1,584 kg/ha national ref; rainfed ~800-1,800, drip ~2,400-5,200)
            base_yield = 1380.0 * p["region_factor"] * p["variety_mult"] * p["irr_mult"] * p["parcel_soil_quality"] * age_curve
            climate_mult = (0.74 + 0.48 * (1.0 - water_stress_full)) * (0.78 + 0.28 * macro_idx)
            density_mult = np.clip(0.78 + (p["tree_density"] / 900.0), 0.84, 1.25)
            disease_penalty = 1.0 - 0.18 * disease_true
            true_yield = base_yield * climate_mult * density_mult * alt_factor * disease_penalty
            true_yield += 300.0 * (ndvi_true - 0.46) + 210.0 * (drone_fruit_load - 0.72) + rng.normal(0, 115.0)
            true_yield = round(float(np.clip(true_yield, 450.0, 5600.0)), 2)

            hist = parcel_history[p["parcel_id"]]
            has_hist = 1.0 if len(hist) > 0 else 0.0
            prev_yield = hist[-1] if len(hist) > 0 else 0.0
            avg_hist = float(np.mean(hist)) if len(hist) > 0 else 0.0
            alt_idx = ((prev_yield - avg_hist) / avg_hist) if (len(hist) >= 2 and avg_hist > 0) else 0.0

            # Emit 3 pre-harvest snapshots: 6m (May 15), 3m (Aug 15), 1m (Oct 15) — strictly < forecast_date
            for months_before in horizons:
                cutoff_month = 11 - months_before  # 5=May (6m), 8=Aug (3m), 10=Oct (1m)
                t_m, p_m, sol_m, rh_m = aggregate_climate_strictly_before(p["region"], campaign, cutoff_month)
                horizon_noise = 0.065 if months_before == 6 else (0.035 if months_before == 3 else 0.015)

                month_ratio = cutoff_month / 11.0
                eta_m = min(et_pot * month_ratio, p_m * 0.75 + irr_supply * month_ratio * 0.85)
                ws_m = float(np.clip(1.0 - eta_m / max(1.0, et_pot * month_ratio), 0.0, 1.0))

                ndvi_obs = float(np.clip(ndvi_true * (0.86 + 0.14 * month_ratio) + rng.normal(0, horizon_noise), 0.18, 0.88))
                ndvi_peak = float(np.clip(ndvi_obs + 0.08 + rng.normal(0, 0.015), 0.22, 0.92))
                ndwi_obs = float(np.clip(-0.10 + 0.45 * (1.0 - ws_m) + rng.normal(0, horizon_noise), -0.35, 0.40))
                disease_obs = float(np.clip(disease_true + rng.normal(0, horizon_noise), 0.0, 1.0))
                drone_fl_obs = float(np.clip(drone_fruit_load + rng.normal(0, horizon_noise * 2.2), 0.1, 1.5))

                rows.append({
                    "parcel_id": p["parcel_id"],
                    "region": p["region"],
                    "variety": p["variety"],
                    "irrigation_mode": p["irrigation_mode"],
                    "campaign": campaign,
                    "forecast_date": f"{campaign}-{cutoff_month:02d}-15",
                    "months_before_harvest": float(months_before),
                    "area_ha": p["area_ha"],
                    "age_years": float(age_now),
                    "tree_count": float(p["tree_count"]),
                    "tree_density": p["tree_density"],
                    "irrigation_encoded": p["irrigation_encoded"],
                    "variety_encoded": p["variety_encoded"],
                    "latitude": p["latitude"],
                    "longitude": p["longitude"],
                    "has_past_harvest": has_hist,
                    "prev_yield_kg_ha": round(prev_yield, 2),
                    "avg_hist_yield_kg_ha": round(avg_hist, 2),
                    "alternate_bearing_idx": round(alt_idx, 4),
                    "temp_mean_c": round(t_m, 2),
                    "precip_cum_mm": round(p_m, 2),
                    "solar_rad_mj": round(sol_m, 2),
                    "rh_mean_pct": round(rh_m, 2),
                    "ndvi_mean": round(ndvi_obs, 4),
                    "ndvi_peak": round(ndvi_peak, 4),
                    "ndwi_mean": round(ndwi_obs, 4),
                    "eta_mm": round(eta_m, 2),
                    "water_stress_idx": round(ws_m, 4),
                    "disease_risk_score": round(disease_obs, 4),
                    "drone_canopy_volume_m3": round(drone_canopy, 2),
                    "drone_fruit_load_idx": round(drone_fl_obs, 4),
                    "yield_kg_ha": true_yield,
                })

            parcel_history[p["parcel_id"]].append(true_yield)

    df = pd.DataFrame(rows)
    df.to_csv(out_path, index=False)
    logger.info("Built Moroccan parcel x campaign dataset (%d rows, mean=%.1f kg/ha) -> %s",
                len(df), df["yield_kg_ha"].mean(), out_path)
    return df


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    dataset = build_parcel_campaign_dataset()
    print(dataset.groupby("irrigation_mode")["yield_kg_ha"].describe().round(1))
    print("Overall mean:", round(float(dataset["yield_kg_ha"].mean()), 1), "kg/ha | Shape:", dataset.shape)
