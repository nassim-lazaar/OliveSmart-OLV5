import sys
from datetime import date
from pathlib import Path
from unittest.mock import MagicMock

import numpy as np
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import earth_obs


def _stac_response(scene_id="S2B_29RNQ_20260709_0_L2A", cloud=1.5, dt="2026-07-09T11:12:00Z"):
    return {
        "features": [
            {
                "id": scene_id,
                "properties": {"datetime": dt, "eo:cloud_cover": cloud},
                "assets": {
                    "red": {"href": "https://example.com/B04.tif", "raster:bands": [{"scale": 0.0001, "offset": -0.1}]},
                    "nir": {"href": "https://example.com/B08.tif", "raster:bands": [{"scale": 0.0001, "offset": -0.1}]},
                    "swir16": {"href": "https://example.com/B11.tif", "raster:bands": [{"scale": 0.0001, "offset": -0.1}]},
                    "scl": {"href": "https://example.com/SCL.tif"},
                },
            }
        ]
    }


def test_build_parcel_bbox_uses_explicit_or_buffer():
    explicit = earth_obs._build_parcel_bbox(31.45, -7.95, bbox=[-8.0, 31.4, -7.9, 31.5])
    assert explicit == (-8.0, 31.4, -7.9, 31.5)

    buffered = earth_obs._build_parcel_bbox(31.45, -7.95, buffer_m=200.0)
    assert buffered[0] < -7.95 < buffered[2]
    assert buffered[1] < 31.45 < buffered[3]


def test_sentinel2_live_with_scl_cloud_masking(monkeypatch):
    mock_resp = MagicMock()
    mock_resp.raise_for_status = MagicMock()
    mock_resp.json.return_value = _stac_response()
    monkeypatch.setattr(earth_obs.requests, "post", lambda *a, **kw: mock_resp)

    # 2x2 arrays; bottom-right pixel is cloud (SCL=9) and must be masked out
    red = np.array([[2000, 2000], [2000, 8000]], dtype=np.float32)
    nir = np.array([[5000, 5000], [5000, 8000]], dtype=np.float32)
    swir = np.array([[3000, 3000], [3000, 8000]], dtype=np.float32)
    scl = np.array([[4, 4], [5, 9]], dtype=np.float32)

    data_map = {
        "https://example.com/B04.tif": (red, 0.0),
        "https://example.com/B08.tif": (nir, 0.0),
        "https://example.com/B11.tif": (swir, 0.0),
        "https://example.com/SCL.tif": (scl, 0.0),
    }
    monkeypatch.setattr(earth_obs, "_read_cog_window", lambda href, bbox, timeout_s: data_map[href])

    res = earth_obs.fetch_sentinel2_l2a(31.45, -7.95, "2026-06-01", "2026-08-31", timeout_s=8.0)
    assert res["provenance"] == "LIVE"
    assert res["scene_id"] == "S2B_29RNQ_20260709_0_L2A"
    assert res["scene_date"] == "2026-07-09"
    assert res["cloud_cover"] == 1.5
    assert res["clear_pixel_ratio"] == pytest.approx(0.75)
    # refl_red = 0.1, refl_nir = 0.4 -> NDVI = (0.4-0.1)/(0.4+0.1) = 0.6
    # refl_swir = 0.2 -> NDMI = (0.4-0.2)/(0.4+0.2) = 0.3333
    assert res["ndvi_mean"] == pytest.approx(0.6, abs=1e-3)
    assert res["ndmi_mean"] == pytest.approx(0.3333, abs=1e-3)


def test_sentinel2_all_pixels_cloud_masked_returns_fallback(monkeypatch):
    mock_resp = MagicMock()
    mock_resp.raise_for_status = MagicMock()
    mock_resp.json.return_value = _stac_response()
    monkeypatch.setattr(earth_obs.requests, "post", lambda *a, **kw: mock_resp)

    arr = np.full((2, 2), 3000.0, dtype=np.float32)
    scl = np.full((2, 2), 9.0, dtype=np.float32)  # High-probability cloud
    monkeypatch.setattr(
        earth_obs,
        "_read_cog_window",
        lambda href, bbox, timeout_s: (scl, 0.0) if "SCL" in href else (arr, 0.0),
    )

    res = earth_obs.fetch_sentinel2_l2a(31.45, -7.95, "2026-06-01", "2026-08-31", timeout_s=8.0)
    assert res["provenance"] == "FALLBACK"
    assert res["reason"] == "all_pixels_cloud_masked"


def test_sentinel2_timeout_and_empty_scene_return_fallback(monkeypatch):
    def _timeout(*a, **kw):
        raise TimeoutError("timed out")

    monkeypatch.setattr(earth_obs.requests, "post", _timeout)
    res_err = earth_obs.fetch_sentinel2_l2a(31.45, -7.95, "2026-06-01", "2026-08-31")
    assert res_err["provenance"] == "FALLBACK"
    assert "stac_search_error" in res_err["reason"]

    empty_resp = MagicMock()
    empty_resp.raise_for_status = MagicMock()
    empty_resp.json.return_value = {"features": []}
    monkeypatch.setattr(earth_obs.requests, "post", lambda *a, **kw: empty_resp)
    res_empty = earth_obs.fetch_sentinel2_l2a(31.45, -7.95, "2026-06-01", "2026-08-31")
    assert res_empty["provenance"] == "FALLBACK"
    assert res_empty["reason"] == "no_low_cloud_scene_found"


def test_wapor_falls_back_from_l2_to_l1_on_nodata(monkeypatch):
    def _fake_meta(mapset, suffix, timeout_s):
        return {
            "code": f"WAPOR-3.{mapset}.{suffix}",
            "href": f"https://example.com/{mapset}/{suffix}.tif",
            "scale": 0.1,
            "offset": 0.0,
            "nodata": -9999.0,
        }

    def _fake_read(href, lat, lon, timeout_s):
        if "L2-AETI-D" in href:
            return -9999.0, -9999.0, 0.1, 0.0  # outside L2 extent / nodata
        return 15.0, -9999.0, 0.1, 0.0  # 1.5 mm/day

    monkeypatch.setattr(earth_obs, "_resolve_wapor_raster_metadata", _fake_meta)
    monkeypatch.setattr(earth_obs, "_read_cog_point", _fake_read)

    res = earth_obs.fetch_wapor_aeti(31.45, -7.95, "2026-07-01", "2026-07-20", timeout_s=8.0)
    assert res["provenance"] == "LIVE"
    assert res["mapset_used"] == "L1-AETI-D"
    # 20 days * 1.5 mm/day = 30.0 mm
    assert res["aeti_mm"] == pytest.approx(30.0, abs=0.1)
    assert res["dekads_sampled"] == 2


def test_wapor_invalid_date_and_enumerate_dekads():
    bad = earth_obs.fetch_wapor_aeti(31.45, -7.95, "bad-date", "2026-07-20")
    assert bad["provenance"] == "FALLBACK"
    assert bad["reason"] == "invalid_date_format"

    dekads = earth_obs._enumerate_overlapping_dekads(date(2026, 6, 1), date(2026, 8, 31))
    assert len(dekads) == 9
    assert dekads[0]["suffix"] == "2026-08-D3"
    assert dekads[-1]["suffix"] == "2026-06-D1"


def test_fetch_parcel_earth_obs_combines_both(monkeypatch):
    monkeypatch.setattr(
        earth_obs,
        "fetch_sentinel2_l2a",
        lambda *a, **kw: {"source": "SENTINEL2", "provenance": "LIVE", "ndvi_mean": 0.41, "ndmi_mean": 0.02},
    )
    monkeypatch.setattr(
        earth_obs,
        "fetch_wapor_aeti",
        lambda *a, **kw: {"source": "WAPOR", "provenance": "LIVE", "aeti_mm": 110.5, "mapset_used": "L2-AETI-D"},
    )

    out = earth_obs.fetch_parcel_earth_obs(31.45, -7.95, "2026-06-01", "2026-08-31")
    assert out["sentinel2"]["provenance"] == "LIVE"
    assert out["wapor"]["provenance"] == "LIVE"
    assert out["elapsed_ms"] >= 0.0
