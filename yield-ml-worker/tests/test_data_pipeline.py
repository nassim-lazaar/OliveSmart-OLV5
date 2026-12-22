import io
import sys
import zipfile
from pathlib import Path
from unittest.mock import MagicMock

import numpy as np
import pandas as pd
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import data_pipeline as dp


def _make_valid_nasa_power_df() -> pd.DataFrame:
    rows = []
    rng = np.random.default_rng(42)
    for reg in dp.MOROCCO_REGIONS:
        for year in range(2018, 2025):
            year_offset = (year - 2021) * 0.4
            for month in range(1, 13):
                rows.append(
                    {
                        "region": reg["region"],
                        "year": year,
                        "month": month,
                        "t2m": round(18.0 + 6.0 * np.sin((month - 3) * np.pi / 6.0) + year_offset + rng.normal(0, 0.3), 2),
                        "precip_mm": round(max(0.0, 35.0 + 20.0 * np.cos(month * np.pi / 6.0) + (year - 2020) * 3.0), 2),
                        "solar_mj": round(16.0 + 5.0 * np.sin((month - 2) * np.pi / 6.0) + year_offset * 0.2, 2),
                        "rh_pct": round(55.0 + 10.0 * np.cos(month * np.pi / 6.0) + year_offset * 0.5, 2),
                    }
                )
    return pd.DataFrame(rows)


def _make_faostat_df() -> pd.DataFrame:
    return pd.DataFrame(
        [
            {"Area": "Morocco", "Item": "Olives", "Element": "Yield", "Year": y, "Unit": "hg/ha", "Value": 15000 + (y - 2018) * 500}
            for y in range(2018, 2025)
        ]
    )


def _isolate_dirs(monkeypatch, tmp_path: Path):
    raw_dir = tmp_path / "raw"
    proc_dir = tmp_path / "processed"
    raw_dir.mkdir(parents=True, exist_ok=True)
    proc_dir.mkdir(parents=True, exist_ok=True)
    monkeypatch.setattr(dp, "DATA_RAW_DIR", raw_dir)
    monkeypatch.setattr(dp, "DATA_PROCESSED_DIR", proc_dir)
    return raw_dir, proc_dir


def test_validate_nasa_power_df_valid():
    df = _make_valid_nasa_power_df()
    dp._validate_nasa_power_df(df)


def test_validate_nasa_power_df_rejects_missing_columns():
    df = pd.DataFrame([{"region": "Oriental", "year": 2020, "month": 1}])
    with pytest.raises(ValueError, match="missing required columns"):
        dp._validate_nasa_power_df(df)


def test_validate_nasa_power_df_rejects_empty():
    cols = ["region", "year", "month", "t2m", "precip_mm", "solar_mj", "rh_pct"]
    with pytest.raises(ValueError, match="empty"):
        dp._validate_nasa_power_df(pd.DataFrame(columns=cols))


def test_validate_nasa_power_df_rejects_single_year():
    df = pd.DataFrame(
        [
            {"region": "Oriental", "year": 2020, "month": 1, "t2m": 12.0, "precip_mm": 10.0, "solar_mj": 10.0, "rh_pct": 60.0},
            {"region": "Oriental", "year": 2020, "month": 2, "t2m": 14.0, "precip_mm": 15.0, "solar_mj": 12.0, "rh_pct": 55.0},
        ]
    )
    with pytest.raises(ValueError, match="fewer than 2 years"):
        dp._validate_nasa_power_df(df)


def test_validate_nasa_power_df_rejects_zero_variance():
    df = pd.DataFrame(
        [
            {"region": "Oriental", "year": 2020, "month": 1, "t2m": 15.0, "precip_mm": 10.0, "solar_mj": 10.0, "rh_pct": 50.0},
            {"region": "Oriental", "year": 2021, "month": 1, "t2m": 15.0, "precip_mm": 12.0, "solar_mj": 12.0, "rh_pct": 55.0},
        ]
    )
    with pytest.raises(ValueError, match="zero variance"):
        dp._validate_nasa_power_df(df)


def test_validate_nasa_power_df_rejects_repeating_synthetic_curve():
    # Non-zero within-year std, zero inter-annual mean std
    df = pd.DataFrame(
        [
            {"region": "Oriental", "year": 2020, "month": 1, "t2m": 10.0, "precip_mm": 10.0, "solar_mj": 8.0, "rh_pct": 50.0},
            {"region": "Oriental", "year": 2020, "month": 2, "t2m": 20.0, "precip_mm": 20.0, "solar_mj": 14.0, "rh_pct": 60.0},
            {"region": "Oriental", "year": 2021, "month": 1, "t2m": 10.0, "precip_mm": 10.0, "solar_mj": 8.0, "rh_pct": 50.0},
            {"region": "Oriental", "year": 2021, "month": 2, "t2m": 20.0, "precip_mm": 20.0, "solar_mj": 14.0, "rh_pct": 60.0},
        ]
    )
    with pytest.raises(ValueError, match="zero inter-annual variance"):
        dp._validate_nasa_power_df(df)


def test_faostat_yield_series_and_index_formats():
    assert dp._faostat_yield_series_kg_ha(pd.DataFrame()) == {}
    assert dp._faostat_yield_index(pd.DataFrame()) == {}

    df_direct = pd.DataFrame({"Year": [2020, 2021, "bad"], "yield_kg_ha": [1200.0, 1800.0, None]})
    series = dp._faostat_yield_series_kg_ha(df_direct)
    assert series == {2020: 1200.0, 2021: 1800.0}
    idx = dp._faostat_yield_index(df_direct)
    assert idx[2020] == pytest.approx(1200.0 / 1500.0)
    assert idx[2021] == pytest.approx(1800.0 / 1500.0)

    df_hg = _make_faostat_df()
    series_hg = dp._faostat_yield_series_kg_ha(df_hg)
    assert series_hg[2018] == pytest.approx(1500.0)

    df_tha = pd.DataFrame(
        [{"Element": "Yield", "Year": 2022, "Unit": "t/ha", "Value": 1.75}]
    )
    assert dp._faostat_yield_series_kg_ha(df_tha) == {2022: 1750.0}

    df_unknown = pd.DataFrame([{"foo": 1}])
    assert dp._faostat_yield_series_kg_ha(df_unknown) == {}


def test_fetch_faostat_from_cache_and_mocked_download(monkeypatch, tmp_path):
    raw_dir, proc_dir = _isolate_dirs(monkeypatch, tmp_path)
    df = _make_faostat_df()
    (raw_dir / "faostat_morocco_olives.csv").write_text(df.to_csv(index=False), encoding="utf-8")

    loaded = dp.fetch_faostat_morocco_olives(force_refresh=False)
    assert len(loaded) == len(df)

    # Test mocked live zip download
    zip_buf = io.BytesIO()
    with zipfile.ZipFile(zip_buf, "w") as zf:
        mixed = pd.concat(
            [
                df,
                pd.DataFrame([{"Area": "Spain", "Item": "Olives", "Element": "Yield", "Year": 2020, "Unit": "hg/ha", "Value": 25000}]),
            ],
            ignore_index=True,
        )
        zf.writestr("Production_Crops_Livestock_E_All_Data.csv", mixed.to_csv(index=False))

    mock_resp = MagicMock()
    mock_resp.content = zip_buf.getvalue()
    mock_resp.raise_for_status = MagicMock()
    monkeypatch.setattr(dp.requests, "get", lambda *a, **kw: mock_resp)

    downloaded = dp.fetch_faostat_morocco_olives(force_refresh=True)
    assert len(downloaded) == len(df)
    assert (downloaded["Area"] == "Morocco").all()
    assert (proc_dir / "faostat_morocco_olives.csv").exists()


def test_fetch_nasa_power_cache_offline_and_mocked_live(monkeypatch, tmp_path):
    _, proc_dir = _isolate_dirs(monkeypatch, tmp_path)

    # Offline without cache raises RuntimeError
    with pytest.raises(RuntimeError, match="allow_live_fetch=False"):
        dp.fetch_nasa_power_regional_monthly(allow_live_fetch=False)

    # Mocked live fetch
    def _mock_get(url, params=None, timeout=30):
        resp = MagicMock()
        resp.raise_for_status = MagicMock()
        t2m, prec, sol, rh = {}, {}, {}, {}
        for y in (2020, 2021):
            for m in (1, 2):
                ym = f"{y}{m:02d}"
                t2m[ym] = 12.0 + m * 3.0 + (y - 2020) * 1.5
                prec[ym] = 1.0 + m * 0.5 + (y - 2020) * 0.3
                sol[ym] = 10.0 + m * 2.0 + (y - 2020) * 0.5
                rh[ym] = 55.0 + m * 3.0 + (y - 2020) * 2.0
        t2m["202013"] = -999.0  # invalid month skipped
        resp.json.return_value = {
            "properties": {"parameter": {"T2M": t2m, "PRECTOTCORR": prec, "ALLSKY_SFC_SW_DWN": sol, "RH2M": rh}}
        }
        return resp

    monkeypatch.setattr(dp.requests, "get", _mock_get)
    fetched = dp.fetch_nasa_power_regional_monthly(start_year=2020, end_year=2021, force_refresh=True)
    assert not fetched.empty
    assert (proc_dir / "nasa_power_morocco_monthly.csv").exists()

    # Load back from cache without network
    monkeypatch.setattr(dp.requests, "get", lambda *a, **kw: (_ for _ in ()).throw(AssertionError("Should not hit network")))
    cached = dp.fetch_nasa_power_regional_monthly(allow_live_fetch=False)
    assert len(cached) == len(fetched)


def test_build_dataset_anti_leakage_horizons_and_history(monkeypatch, tmp_path):
    raw_dir, proc_dir = _isolate_dirs(monkeypatch, tmp_path)
    _make_faostat_df().to_csv(raw_dir / "faostat_morocco_olives.csv", index=False)
    _make_valid_nasa_power_df().to_csv(proc_dir / "nasa_power_morocco_monthly.csv", index=False)

    df = dp.build_parcel_campaign_dataset(
        n_parcels=12,
        campaigns=(2020, 2021, 2022),
        horizons=(6, 3, 1),
        allow_live_fetch=False,
    )
    assert len(df) == 12 * 3 * 3
    assert set(df["months_before_harvest"].unique()) == {6.0, 3.0, 1.0}
    assert (df["yield_kg_ha"] >= 450.0).all()
    assert (df["yield_kg_ha"] <= 5600.0).all()
    assert (df["forecast_date"] < df["campaign"].astype(str) + "-11-15").all()
    assert not df.isna().any().any()

    # Anti-leakage on parcel history
    p1 = df[df["parcel_id"] == "MA-OLV-0001"].sort_values(["campaign", "months_before_harvest"])
    first_camp = p1[p1["campaign"] == 2020]
    assert (first_camp["has_past_harvest"] == 0.0).all()
    assert (first_camp["prev_yield_kg_ha"] == 0.0).all()
    second_camp = p1[p1["campaign"] == 2021]
    assert (second_camp["has_past_harvest"] == 1.0).all()
    assert (second_camp["prev_yield_kg_ha"] == first_camp["yield_kg_ha"].iloc[0]).all()


def test_build_dataset_local_csv_schema_loading(monkeypatch, tmp_path):
    raw_dir, proc_dir = _isolate_dirs(monkeypatch, tmp_path)
    local_df = pd.DataFrame(
        {
            "parcel_id": ["P-1", "P-2"],
            "campaign": [2023, 2023],
            "yield_kg_ha": [1450.0, 2100.0],
        }
    )
    local_df.to_csv(raw_dir / "morocco_parcels.csv", index=False)

    loaded = dp.build_parcel_campaign_dataset(allow_live_fetch=False)
    assert list(loaded.columns) == ["parcel_id", "campaign", "yield_kg_ha"]
    assert len(loaded) == 2

    # If local CSV lacks yield_kg_ha, falls back to FAOSTAT + POWER builder
    (raw_dir / "morocco_parcels.csv").write_text("parcel_id,campaign\nP-1,2023\n", encoding="utf-8")
    _make_valid_nasa_power_df().to_csv(proc_dir / "nasa_power_morocco_monthly.csv", index=False)
    built = dp.build_parcel_campaign_dataset(n_parcels=6, campaigns=(2021, 2022), allow_live_fetch=False)
    assert "yield_kg_ha" in built.columns
    assert len(built) == 6 * 2 * 3
