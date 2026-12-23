"""
Zero-key real Earth Observation adapter for OliveSmart [OLV-5]:
  1. Sentinel-2 L2A via Element84 AWS Earth Search STAC (`sentinel-2-l2a`)
     with windowed COG reads for B04 (red), B08 (nir), B11 (swir16), and SCL cloud mask.
  2. FAO WaPOR v3 actual evapotranspiration (`L2-AETI-D` with `L1-AETI-D` fallback)
     via FAO GISMGR v2 catalog with tiny windowed COG pixel reads at (lon, lat).

Strict timeouts keep combined latency <= 8s and every source returns explicit
`provenance`: "LIVE" when real raster pixels were read, or "FALLBACK" with a `reason`.
"""

from __future__ import annotations

import calendar
import logging
import math
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime
from typing import Any

import numpy as np
import requests

logger = logging.getLogger("olivesmart.earth_obs")

STAC_SEARCH_URL = "https://earth-search.aws.element84.com/v1/search"
STAC_COLLECTION = "sentinel-2-l2a"
WAPOR_MAPSETS_URL = "https://data.apps.fao.org/gismgr/api/v2/catalog/workspaces/WAPOR-3/mapsets"
WAPOR_MAPSETS_PRIORITY = ("L2-AETI-D", "L1-AETI-D")

DEFAULT_TIMEOUT_S = 8.0
DEFAULT_BUFFER_M = 200.0
MAX_CLOUD_COVER_PCT = 40.0
MAX_WAPOR_DEKADS = 4

# Sentinel-2 Scene Classification Layer (SCL) valid clear-surface classes:
# 4=Vegetation, 5=Not-vegetated/bare soil, 6=Water, 7=Unclassified
SCL_CLEAR_CLASSES = (4, 5, 6, 7)


def _build_parcel_bbox(
    lat: float,
    lon: float,
    buffer_m: float = DEFAULT_BUFFER_M,
    bbox: list[float] | None = None,
) -> tuple[float, float, float, float]:
    """Returns WGS84 (min_lon, min_lat, max_lon, max_lat) around the parcel."""
    if bbox is not None and len(bbox) == 4:
        min_lon, min_lat, max_lon, max_lat = (float(v) for v in bbox)
        if min_lon < max_lon and min_lat < max_lat:
            return min_lon, min_lat, max_lon, max_lat
    dlat = buffer_m / 111_320.0
    cos_lat = max(0.1, math.cos(math.radians(lat)))
    dlon = buffer_m / (111_320.0 * cos_lat)
    return (lon - dlon, lat - dlat, lon + dlon, lat + dlat)


def _rasterio_module():
    import rasterio
    from rasterio.enums import Resampling
    from rasterio.warp import transform, transform_bounds
    from rasterio.windows import Window, from_bounds

    return rasterio, Resampling, transform, transform_bounds, Window, from_bounds


def _resolve_asset(assets: dict[str, Any], candidates: tuple[str, ...]) -> dict[str, Any] | None:
    for key in candidates:
        asset = assets.get(key)
        if isinstance(asset, dict) and asset.get("href"):
            return asset
    return None


def _scale_offset_from_asset(asset: dict[str, Any], default_scale: float, default_offset: float) -> tuple[float, float]:
    bands = asset.get("raster:bands")
    if isinstance(bands, list) and bands and isinstance(bands[0], dict):
        scale = float(bands[0].get("scale", default_scale))
        offset = float(bands[0].get("offset", default_offset))
        return scale, offset
    return default_scale, default_offset


def _read_cog_window(
    href: str,
    wgs84_bbox: tuple[float, float, float, float],
    timeout_s: float,
    out_shape: tuple[int, int] | None = None,
    resampling_mode: str = "nearest",
) -> tuple[np.ndarray, float | None]:
    """Reads only the tiny parcel bounding-box window from a remote COG."""
    rasterio, Resampling, _transform, transform_bounds, Window, from_bounds = _rasterio_module()
    env_opts = {
        "GDAL_DISABLE_READDIR_ON_OPEN": "EMPTY_DIR",
        "CPL_VSIL_CURL_ALLOWED_EXTENSIONS": ".tif,.tiff,.TIF,.TIFF",
        "GDAL_HTTP_TIMEOUT": str(max(1, int(math.ceil(timeout_s)))),
        "GDAL_HTTP_MAX_RETRY": "1",
        "GDAL_HTTP_MERGE_CONSECUTIVE_RANGES": "YES",
        "AWS_NO_SIGN_REQUEST": "YES",
    }
    resampling = Resampling.nearest if resampling_mode == "nearest" else Resampling.bilinear
    with rasterio.Env(**env_opts), rasterio.open(href) as src:
        proj_bounds = transform_bounds("EPSG:4326", src.crs, *wgs84_bbox, densify_pts=4)
        win = from_bounds(*proj_bounds, transform=src.transform)
        win = win.round_offsets().round_lengths()
        full = Window(0, 0, src.width, src.height)
        clipped = win.intersection(full)
        if clipped.width < 1 or clipped.height < 1:
            raise ValueError("Parcel bbox does not intersect raster extent")
        kwargs: dict[str, Any] = {"window": clipped}
        if out_shape is not None:
            kwargs["out_shape"] = out_shape
            kwargs["resampling"] = resampling
        data = src.read(1, **kwargs).astype(np.float32)
        return data, src.nodata


def _apply_s2_reflectance(arr: np.ndarray, nodata: float | None, scale: float, offset: float) -> np.ndarray:
    valid = np.isfinite(arr)
    if nodata is not None:
        valid &= arr != float(nodata)
    valid &= arr > 0.0
    refl = np.full(arr.shape, np.nan, dtype=np.float32)
    refl[valid] = np.clip(arr[valid] * scale + offset, 0.0, 1.5)
    return refl


def _compute_s2_indices(
    red: np.ndarray,
    nir: np.ndarray,
    swir16: np.ndarray,
    scl: np.ndarray,
) -> dict[str, float] | None:
    clear_mask = np.isin(np.rint(scl).astype(np.int32), SCL_CLEAR_CLASSES)
    total_px = int(scl.size)
    clear_px = int(np.sum(clear_mask))
    if total_px == 0 or clear_px == 0:
        return None

    ndvi_denom = nir + red
    ndvi_valid = clear_mask & np.isfinite(nir) & np.isfinite(red) & (np.abs(ndvi_denom) > 1e-6)
    ndmi_denom = nir + swir16
    ndmi_valid = clear_mask & np.isfinite(nir) & np.isfinite(swir16) & (np.abs(ndmi_denom) > 1e-6)
    if int(np.sum(ndvi_valid)) == 0:
        return None

    ndvi_vals = np.clip((nir[ndvi_valid] - red[ndvi_valid]) / ndvi_denom[ndvi_valid], -1.0, 1.0)
    ndvi_mean = float(np.mean(ndvi_vals))
    ndvi_peak = float(np.percentile(ndvi_vals, 90))

    if int(np.sum(ndmi_valid)) > 0:
        ndmi_vals = np.clip((nir[ndmi_valid] - swir16[ndmi_valid]) / ndmi_denom[ndmi_valid], -1.0, 1.0)
        ndmi_mean = float(np.mean(ndmi_vals))
    else:
        ndmi_mean = 0.0

    return {
        "ndvi_mean": round(ndvi_mean, 4),
        "ndvi_peak": round(ndvi_peak, 4),
        "ndmi_mean": round(ndmi_mean, 4),
        "clear_pixel_ratio": round(clear_px / total_px, 4),
    }


def _fallback_payload(source: str, reason: str) -> dict[str, Any]:
    return {"source": source, "provenance": "FALLBACK", "reason": reason}


def fetch_sentinel2_l2a(
    lat: float,
    lon: float,
    start_date: str,
    end_date: str,
    bbox: list[float] | None = None,
    timeout_s: float = DEFAULT_TIMEOUT_S,
) -> dict[str, Any]:
    """Fetches real Sentinel-2 L2A NDVI/NDMI via Element84 STAC windowed COG reads."""
    deadline = time.monotonic() + max(1.0, timeout_s)
    wgs84_bbox = _build_parcel_bbox(lat, lon, DEFAULT_BUFFER_M, bbox)
    search_payload = {
        "collections": [STAC_COLLECTION],
        "bbox": list(wgs84_bbox),
        "datetime": f"{start_date}T00:00:00Z/{end_date}T23:59:59Z",
        "limit": 5,
        "query": {"eo:cloud_cover": {"lt": MAX_CLOUD_COVER_PCT}},
        "sortby": [
            {"field": "properties.eo:cloud_cover", "direction": "asc"},
            {"field": "properties.datetime", "direction": "desc"},
        ],
    }

    try:
        remaining = max(0.5, min(3.5, deadline - time.monotonic()))
        resp = requests.post(STAC_SEARCH_URL, json=search_payload, timeout=remaining)
        resp.raise_for_status()
        features = resp.json().get("features") or []
    except Exception as exc:
        logger.warning("Sentinel-2 STAC search failed: %s", exc)
        return _fallback_payload("SENTINEL2", f"stac_search_error:{type(exc).__name__}")

    if not features:
        return _fallback_payload("SENTINEL2", "no_low_cloud_scene_found")

    item = features[0]
    assets = item.get("assets") or {}
    props = item.get("properties") or {}
    red_asset = _resolve_asset(assets, ("red", "B04"))
    nir_asset = _resolve_asset(assets, ("nir", "B08"))
    swir_asset = _resolve_asset(assets, ("swir16", "B11"))
    scl_asset = _resolve_asset(assets, ("scl", "SCL"))

    if not (red_asset and nir_asset and swir_asset and scl_asset):
        return _fallback_payload("SENTINEL2", "missing_required_cog_assets")

    try:
        rem = deadline - time.monotonic()
        if rem <= 0.4:
            return _fallback_payload("SENTINEL2", "timeout_before_cog_read")

        band_timeout = max(2.0, min(6.0, rem))
        # Read sequentially inside a single GDAL Env (rasterio.Env is not thread-safe across concurrent opens)
        red_raw, red_nd = _read_cog_window(red_asset["href"], wgs84_bbox, band_timeout)
        nir_raw, nir_nd = _read_cog_window(nir_asset["href"], wgs84_bbox, band_timeout)
        swir_raw, swir_nd = _read_cog_window(swir_asset["href"], wgs84_bbox, band_timeout)
        scl_raw, _scl_nd = _read_cog_window(scl_asset["href"], wgs84_bbox, band_timeout)

        target_shape = red_raw.shape
        if nir_raw.shape != target_shape:
            nir_raw = _resize_nearest(nir_raw, target_shape)
        if swir_raw.shape != target_shape:
            swir_raw = _resize_nearest(swir_raw, target_shape)
        if scl_raw.shape != target_shape:
            scl_raw = _resize_nearest(scl_raw, target_shape)

        red_scale, red_off = _scale_offset_from_asset(red_asset, 0.0001, 0.0)
        nir_scale, nir_off = _scale_offset_from_asset(nir_asset, 0.0001, 0.0)
        swir_scale, swir_off = _scale_offset_from_asset(swir_asset, 0.0001, 0.0)

        red = _apply_s2_reflectance(red_raw, red_nd, red_scale, red_off)
        nir = _apply_s2_reflectance(nir_raw, nir_nd, nir_scale, nir_off)
        swir16 = _apply_s2_reflectance(swir_raw, swir_nd, swir_scale, swir_off)

        indices = _compute_s2_indices(red, nir, swir16, scl_raw)
        if indices is None:
            return _fallback_payload("SENTINEL2", "all_pixels_cloud_masked")

        scene_dt = str(props.get("datetime", ""))[:10] or None
        cloud_cover = round(float(props.get("eo:cloud_cover", 0.0)), 2)
        return {
            "source": "SENTINEL2",
            "provenance": "LIVE",
            "scene_id": item.get("id"),
            "scene_date": scene_dt,
            "cloud_cover": cloud_cover,
            **indices,
        }
    except Exception as exc:
        logger.warning("Sentinel-2 COG read failed for %s: %s", item.get("id"), exc)
        return _fallback_payload("SENTINEL2", f"cog_read_error:{type(exc).__name__}")


def _resize_nearest(arr: np.ndarray, target_shape: tuple[int, int]) -> np.ndarray:
    """Nearest-neighbor 2D resampling without extra scipy/PIL dependencies."""
    th, tw = target_shape
    sh, sw = arr.shape
    row_idx = np.clip(np.rint(np.linspace(0, sh - 1, th)).astype(np.int32), 0, sh - 1)
    col_idx = np.clip(np.rint(np.linspace(0, sw - 1, tw)).astype(np.int32), 0, sw - 1)
    return arr[np.ix_(row_idx, col_idx)]


def _extract_wapor_download_url(item: dict[str, Any]) -> str | None:
    for key in ("downloadUrl", "href", "url"):
        val = item.get(key)
        if isinstance(val, str) and val.startswith("http"):
            return val
    assets = item.get("assets")
    if isinstance(assets, list):
        for asset in assets:
            if isinstance(asset, dict):
                href = asset.get("downloadUrl") or asset.get("href") or asset.get("url")
                if isinstance(href, str) and href.startswith("http"):
                    return href
    return None


def _read_cog_point(href: str, lat: float, lon: float, timeout_s: float) -> tuple[float, float | None, float, float]:
    """Reads a single 1x1 COG pixel at WGS84 (lon, lat) and returns (raw, nodata, scale, offset)."""
    rasterio, _Resampling, transform, _transform_bounds, Window, _from_bounds = _rasterio_module()
    env_opts = {
        "GDAL_DISABLE_READDIR_ON_OPEN": "EMPTY_DIR",
        "CPL_VSIL_CURL_ALLOWED_EXTENSIONS": ".tif,.tiff,.TIF,.TIFF",
        "GDAL_HTTP_TIMEOUT": str(max(1, int(math.ceil(timeout_s)))),
        "GDAL_HTTP_MAX_RETRY": "0",
    }
    with rasterio.Env(**env_opts), rasterio.open(href) as src:
        xs, ys = transform("EPSG:4326", src.crs, [lon], [lat])
        row, col = src.index(xs[0], ys[0])
        if not (0 <= row < src.height and 0 <= col < src.width):
            raise ValueError("Coordinate outside raster extent")
        arr = src.read(1, window=Window(col, row, 1, 1))
        raw = float(arr[0, 0])
        scale = float(src.scales[0]) if src.scales and src.scales[0] else 1.0
        offset = float(src.offsets[0]) if src.offsets and src.offsets[0] else 0.0
        return raw, src.nodata, scale, offset


def _enumerate_overlapping_dekads(start_dt: date, end_dt: date) -> list[dict[str, Any]]:
    """Generates all FAO WaPOR v3 dekads overlapping [start_dt, end_dt], newest first."""
    dekads: list[dict[str, Any]] = []
    year, month = start_dt.year, start_dt.month
    while (year, month) <= (end_dt.year, end_dt.month):
        last_day = calendar.monthrange(year, month)[1]
        for dekad, (d1, d2) in ((1, (1, 10)), (2, (11, 20)), (3, (21, last_day))):
            ds = date(year, month, d1)
            de = date(year, month, d2)
            if de >= start_dt and ds <= end_dt:
                dekads.append({
                    "suffix": f"{year:04d}-{month:02d}-D{dekad}",
                    "d_start": ds,
                    "d_end": de,
                    "n_days": (de - ds).days + 1,
                })
        month += 1
        if month > 12:
            month = 1
            year += 1
    dekads.reverse()
    return dekads


def _select_evenly_spaced(items: list[dict[str, Any]], max_count: int) -> list[dict[str, Any]]:
    if len(items) <= max_count:
        return items
    indices = np.linspace(0, len(items) - 1, max_count)
    seen: set[int] = set()
    picked: list[dict[str, Any]] = []
    for raw_idx in indices:
        idx = int(round(raw_idx))
        if idx not in seen:
            seen.add(idx)
            picked.append(items[idx])
    return picked


def _resolve_wapor_raster_metadata(mapset: str, dekad_suffix: str, timeout_s: float) -> dict[str, Any] | None:
    """Queries FAO GISMGR v2 single-raster metadata endpoint (fast, avoids pagination limits)."""
    code = f"WAPOR-3.{mapset}.{dekad_suffix}"
    url = f"{WAPOR_MAPSETS_URL}/{mapset}/rasters/{code}"
    resp = requests.get(url, timeout=max(0.5, min(3.5, timeout_s)))
    if resp.status_code == 404:
        return None
    resp.raise_for_status()
    payload = resp.json()
    item = payload.get("response") if isinstance(payload, dict) else None
    if not isinstance(item, dict):
        return None
    href = _extract_wapor_download_url(item)
    if not href:
        return None
    return {
        "code": code,
        "href": href,
        "scale": float(item["scale"]) if item.get("scale") is not None else None,
        "offset": float(item["offset"]) if item.get("offset") is not None else None,
        "nodata": float(item["noDataValue"]) if item.get("noDataValue") is not None else None,
    }


def _convert_wapor_pixel_to_mm(
    raw: float,
    nodata: float | None,
    scale: float,
    offset: float,
    n_days: int,
) -> float | None:
    if not math.isfinite(raw):
        return None
    if nodata is not None and math.isclose(raw, float(nodata), rel_tol=0.0, abs_tol=1e-6):
        return None
    if raw < -9000.0:
        return None
    # WaPOR v3 GeoTIFFs store scaled daily AETI (mm/day) with GDAL scale (typically 0.1).
    # If a COG does not encode a scale factor (< 0.99), apply FAO's documented 0.1 factor.
    eff_scale = scale if (0.0 < scale < 0.99) else 0.1
    mm_per_day = raw * eff_scale + offset
    if mm_per_day < 0.0:
        return None
    return mm_per_day * n_days


def fetch_wapor_aeti(
    lat: float,
    lon: float,
    start_date: str,
    end_date: str,
    timeout_s: float = DEFAULT_TIMEOUT_S,
) -> dict[str, Any]:
    """Fetches real FAO WaPOR v3 dekadal AETI (mm) preferring L2-AETI-D with L1-AETI-D fallback."""
    deadline = time.monotonic() + max(1.0, timeout_s)
    try:
        start_dt = datetime.strptime(start_date, "%Y-%m-%d").date()
        end_dt = datetime.strptime(end_date, "%Y-%m-%d").date()
    except ValueError:
        return _fallback_payload("WAPOR", "invalid_date_format")

    all_dekads = _enumerate_overlapping_dekads(start_dt, end_dt)
    if not all_dekads:
        return _fallback_payload("WAPOR", "no_overlapping_dekads")

    selected = _select_evenly_spaced(all_dekads, MAX_WAPOR_DEKADS)
    last_reason = "no_valid_wapor_pixels"
    for mapset in WAPOR_MAPSETS_PRIORITY:
        rem = deadline - time.monotonic()
        if rem <= 0.6:
            return _fallback_payload("WAPOR", "timeout_budget_exhausted")

        dekad_values: list[float] = []
        valid_days = 0
        latest_dekad: str | None = None
        try:
            # Fetch metadata in parallel, then read COGs sequentially (GDAL Env thread safety)
            with ThreadPoolExecutor(max_workers=min(4, len(selected))) as pool:
                meta_futs = [
                    (d, pool.submit(_resolve_wapor_raster_metadata, mapset, d["suffix"], min(3.0, rem)))
                    for d in selected
                ]
                resolved = []
                for d, fut in meta_futs:
                    try:
                        meta = fut.result()
                        if meta is not None:
                            resolved.append((d, meta))
                    except Exception as exc:
                        logger.debug("WaPOR %s metadata failed for %s: %s", mapset, d["suffix"], exc)

            for d, meta in resolved:
                rem_px = deadline - time.monotonic()
                if rem_px <= 0.3:
                    break
                try:
                    raw, cog_nodata, cog_scale, cog_offset = _read_cog_point(meta["href"], lat, lon, min(4.0, rem_px))
                    eff_nodata = meta["nodata"] if meta["nodata"] is not None else cog_nodata
                    eff_scale = meta["scale"] if meta["scale"] is not None else cog_scale
                    eff_offset = meta["offset"] if meta["offset"] is not None else cog_offset
                    mm_val = _convert_wapor_pixel_to_mm(raw, eff_nodata, eff_scale, eff_offset, d["n_days"])
                    if mm_val is not None:
                        dekad_values.append(mm_val)
                        valid_days += d["n_days"]
                        d_end_iso = d["d_end"].isoformat()
                        if latest_dekad is None or d_end_iso > latest_dekad:
                            latest_dekad = d_end_iso
                except Exception as exc:
                    logger.debug("WaPOR %s pixel read failed for %s: %s", mapset, d["suffix"], exc)
        except Exception as exc:
            logger.warning("WaPOR %s fetch failed: %s", mapset, exc)
            last_reason = f"{mapset}_error:{type(exc).__name__}"
            continue

        if dekad_values:
            window_days = max(1, (end_dt - start_dt).days + 1)
            sampled_mm = float(sum(dekad_values))
            scaled_mm = sampled_mm * (window_days / max(1, valid_days)) if len(all_dekads) > len(dekad_values) else sampled_mm
            return {
                "source": "WAPOR",
                "provenance": "LIVE",
                "mapset_used": mapset,
                "aeti_mm": round(scaled_mm, 2),
                "aeti_daily_mean_mm": round(sampled_mm / max(1, valid_days), 3),
                "dekads_sampled": len(dekad_values),
                "dekads_total": len(all_dekads),
                "latest_dekad": latest_dekad,
            }
        last_reason = f"{mapset}_nodata_or_outside_extent"

    return _fallback_payload("WAPOR", last_reason)


def fetch_parcel_earth_obs(
    lat: float,
    lon: float,
    start_date: str,
    end_date: str,
    bbox: list[float] | None = None,
    timeout_s: float = DEFAULT_TIMEOUT_S,
) -> dict[str, Any]:
    """Fetches Sentinel-2 L2A and FAO WaPOR v3 within a strict timeout budget.

    Uses GDAL reads sequentially (thread-safe) with a shared deadline budget.
    """
    t0 = time.perf_counter()
    budget = max(1.0, min(DEFAULT_TIMEOUT_S, float(timeout_s)))
    s2_budget = max(2.0, budget * 0.65)
    s2_res = fetch_sentinel2_l2a(lat, lon, start_date, end_date, bbox, s2_budget)
    elapsed_s = time.perf_counter() - t0
    wapor_budget = max(2.0, budget - elapsed_s)
    wapor_res = fetch_wapor_aeti(lat, lon, start_date, end_date, wapor_budget)

    elapsed_ms = round((time.perf_counter() - t0) * 1000.0, 1)
    return {
        "lat": round(lat, 6),
        "lon": round(lon, 6),
        "start_date": start_date,
        "end_date": end_date,
        "sentinel2": s2_res,
        "wapor": wapor_res,
        "elapsed_ms": elapsed_ms,
    }
