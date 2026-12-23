package ma.emsi.olivesmart.feature.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ma.emsi.olivesmart.feature.domain.DataProvenance;
import ma.emsi.olivesmart.feature.domain.ExternalDataCacheEntry;
import ma.emsi.olivesmart.feature.repository.ExternalDataCacheRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Non-blocking WebClient adapter for:
 *   1. NASA POWER monthly agro-climate (live zero-key API, 7s timeout)
 *   2. Real Sentinel-2 L2A NDVI/NDMI & FAO WaPOR v3 AETI via yield-ml-worker `/earth-obs/parcel`
 *
 * Enforces strict < forecastDate anti-leakage, DB-backed response caching keyed by rounded
 * (lat, lon) + date window, and explicit LIVE / FALLBACK / PROXY provenance tracking.
 */
@Component
public class ExternalDataClient {

    private static final Logger log = LoggerFactory.getLogger(ExternalDataClient.class);
    private static final TypeReference<Map<String, Double>> DOUBLE_MAP_TYPE = new TypeReference<>() {};

    private final WebClient webClient;
    private final String nasaPowerUrl;
    private final String mlWorkerUrl;
    private final Duration nasaTimeout;
    private final Duration earthObsTimeout;
    private final Duration liveCacheTtl;
    private final Duration fallbackCacheTtl;
    private final ExternalDataCacheRepository cacheRepository;
    private final ObjectMapper objectMapper;

    public record SourceResult(Map<String, Double> values, DataProvenance provenance, String reason) {
    }

    public record EarthObsResult(SourceResult sentinel2, SourceResult wapor) {
    }

    @Autowired
    public ExternalDataClient(
            WebClient.Builder webClientBuilder,
            ExternalDataCacheRepository cacheRepository,
            ObjectMapper objectMapper,
            @Value("${olivesmart.external.nasa-power-url:https://power.larc.nasa.gov/api/temporal/monthly/point}") String nasaPowerUrl,
            @Value("${olivesmart.external.ml-worker-url:http://yield-ml-worker:8090}") String mlWorkerUrl,
            @Value("${olivesmart.external.timeout-seconds:7}") long timeoutSeconds,
            @Value("${olivesmart.external.earth-obs-timeout-seconds:8}") long earthObsTimeoutSeconds,
            @Value("${olivesmart.external.cache-ttl-hours:6}") long liveCacheTtlHours,
            @Value("${olivesmart.external.fallback-cache-minutes:10}") long fallbackCacheTtlMinutes
    ) {
        this.webClient = webClientBuilder.build();
        this.cacheRepository = cacheRepository;
        this.objectMapper = objectMapper;
        this.nasaPowerUrl = nasaPowerUrl;
        this.mlWorkerUrl = mlWorkerUrl.replaceAll("/+$", "");
        this.nasaTimeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
        this.earthObsTimeout = Duration.ofSeconds(Math.max(1, earthObsTimeoutSeconds));
        this.liveCacheTtl = Duration.ofHours(Math.max(1, liveCacheTtlHours));
        this.fallbackCacheTtl = Duration.ofMinutes(Math.max(1, fallbackCacheTtlMinutes));
    }

    public Map<String, Double> fetchNasaPowerClimate(double lat, double lon, int campaign, LocalDate forecastDate) {
        return fetchNasaPowerClimateWithProvenance(lat, lon, campaign, forecastDate).values();
    }

    public SourceResult fetchNasaPowerClimateWithProvenance(double lat, double lon, int campaign, LocalDate forecastDate) {
        int startYear = Math.max(2000, campaign - 1);
        int endYear = Math.min(campaign, forecastDate.getYear());
        int cutoffYm = forecastDate.getYear() * 100 + forecastDate.getMonthValue();
        String cacheKey = buildCacheKey("NASA_POWER", lat, lon, startYear + "-01-01", forecastDate.toString());

        Optional<SourceResult> cached = readCache(cacheKey);
        if (cached.isPresent()) {
            return cached.get();
        }

        String uri = String.format(Locale.US,
                "%s?parameters=T2M,PRECTOTCORR,ALLSKY_SFC_SW_DWN,RH2M&community=AG&longitude=%.4f&latitude=%.4f&start=%d&end=%d&format=JSON",
                nasaPowerUrl, lon, lat, startYear, endYear
        );

        try {
            JsonNode root = webClient.get()
                    .uri(uri)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .timeout(nasaTimeout)
                    .block();

            JsonNode params = root != null ? root.path("properties").path("parameter") : null;
            if (params != null && !params.isMissingNode()) {
                double t2m = averageStrictlyBefore(params.path("T2M"), cutoffYm);
                double precipMm = sumMonthlyPrecipStrictlyBefore(params.path("PRECTOTCORR"), cutoffYm);
                double solar = averageStrictlyBefore(params.path("ALLSKY_SFC_SW_DWN"), cutoffYm);
                double rh = averageStrictlyBefore(params.path("RH2M"), cutoffYm);

                if (!Double.isNaN(t2m) && !Double.isNaN(precipMm)) {
                    Map<String, Double> result = new LinkedHashMap<>();
                    result.put("temp_mean_c", round2(t2m));
                    result.put("precip_cum_mm", round2(precipMm));
                    result.put("solar_rad_mj", round2(Double.isNaN(solar) ? 19.5 : solar));
                    result.put("rh_mean_pct", round2(Double.isNaN(rh) ? 55.0 : rh));
                    log.info("Fetched LIVE NASA POWER climate for ({},{}) before {}", lat, lon, forecastDate);
                    SourceResult live = new SourceResult(result, DataProvenance.LIVE, null);
                    writeCache(cacheKey, "NASA_POWER", live);
                    return live;
                }
            }
            return cacheAndReturnFallback(cacheKey, "NASA_POWER",
                    buildNasaFallback(lat, forecastDate), "empty_or_incomplete_nasa_payload");
        } catch (Exception ex) {
            log.warn("NASA POWER live call failed ({}); using FALLBACK agro-climate estimate", ex.getMessage());
            return cacheAndReturnFallback(cacheKey, "NASA_POWER",
                    buildNasaFallback(lat, forecastDate), "nasa_power_error:" + ex.getClass().getSimpleName());
        }
    }

    /**
     * Fetches real Sentinel-2 L2A (NDVI/NDMI) and real FAO WaPOR v3 (AETI) via yield-ml-worker.
     * Falls back cleanly to deterministic formulas ONLY when remote fetch fails/times out,
     * tagging those outputs explicitly as {@link DataProvenance#FALLBACK}.
     */
    public EarthObsResult fetchEarthObservations(
            double lat,
            double lon,
            double tempMeanC,
            double precipCumMm,
            String irrigationMode,
            LocalDate forecastDate
    ) {
        LocalDate endDate = forecastDate.minusDays(1);
        LocalDate startDate = endDate.minusDays(90);
        String s2Key = buildCacheKey("SENTINEL2", lat, lon, startDate.toString(), endDate.toString());
        String waporKey = buildCacheKey("WAPOR", lat, lon, startDate.toString(), endDate.toString());

        Optional<SourceResult> cachedS2 = readCache(s2Key);
        Optional<SourceResult> cachedWapor = readCache(waporKey);
        if (cachedS2.isPresent() && cachedWapor.isPresent()) {
            return new EarthObsResult(cachedS2.get(), cachedWapor.get());
        }

        Map<String, Object> reqBody = new LinkedHashMap<>();
        reqBody.put("lat", lat);
        reqBody.put("lon", lon);
        reqBody.put("start_date", startDate.toString());
        reqBody.put("end_date", endDate.toString());

        SourceResult s2Result;
        SourceResult waporResult;
        try {
            JsonNode root = webClient.post()
                    .uri(mlWorkerUrl + "/earth-obs/parcel")
                    .bodyValue(reqBody)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .timeout(earthObsTimeout)
                    .block();

            s2Result = parseSentinel2Result(root != null ? root.path("sentinel2") : null, lat, irrigationMode, forecastDate);
            waporResult = parseWaporResult(root != null ? root.path("wapor") : null, tempMeanC, precipCumMm, irrigationMode, forecastDate);
        } catch (Exception ex) {
            String reason = "earth_obs_worker_error:" + ex.getClass().getSimpleName();
            log.warn("Earth observation call to yield-ml-worker failed ({}); using FALLBACK formulas", ex.getMessage());
            s2Result = new SourceResult(buildSentinel2Fallback(lat, irrigationMode, forecastDate), DataProvenance.FALLBACK, reason);
            waporResult = new SourceResult(buildWaporFallback(tempMeanC, precipCumMm, irrigationMode, forecastDate), DataProvenance.FALLBACK, reason);
        }

        writeCache(s2Key, "SENTINEL2", s2Result);
        writeCache(waporKey, "WAPOR", waporResult);
        return new EarthObsResult(s2Result, waporResult);
    }

    public Map<String, Double> fetchSentinel2Indices(double lat, double lon, String irrigationMode, LocalDate forecastDate) {
        return buildSentinel2Fallback(lat, irrigationMode, forecastDate);
    }

    public Map<String, Double> fetchWaporEvapotranspiration(double tempMeanC, double precipCumMm, String irrigationMode, LocalDate forecastDate) {
        return buildWaporFallback(tempMeanC, precipCumMm, irrigationMode, forecastDate);
    }

    private SourceResult parseSentinel2Result(JsonNode node, double lat, String irrigationMode, LocalDate forecastDate) {
        if (node != null && "LIVE".equalsIgnoreCase(node.path("provenance").asText())
                && node.has("ndvi_mean") && node.get("ndvi_mean").isNumber()) {
            double ndviMean = node.path("ndvi_mean").asDouble();
            double ndviPeak = node.has("ndvi_peak") && node.get("ndvi_peak").isNumber()
                    ? node.path("ndvi_peak").asDouble()
                    : Math.min(0.95, ndviMean + 0.08);
            double ndmiMean = node.has("ndmi_mean") && node.get("ndmi_mean").isNumber()
                    ? node.path("ndmi_mean").asDouble()
                    : 0.0;
            Map<String, Double> live = new LinkedHashMap<>();
            live.put("ndvi_mean", round3(ndviMean));
            live.put("ndvi_peak", round3(ndviPeak));
            live.put("ndwi_mean", round3(ndmiMean));
            log.info("Using LIVE Sentinel-2 L2A scene={} NDVI={} NDMI={}",
                    node.path("scene_id").asText("unknown"), live.get("ndvi_mean"), live.get("ndwi_mean"));
            return new SourceResult(live, DataProvenance.LIVE, null);
        }
        String reason = node != null ? node.path("reason").asText("sentinel2_unavailable") : "sentinel2_missing_response";
        return new SourceResult(buildSentinel2Fallback(lat, irrigationMode, forecastDate), DataProvenance.FALLBACK, reason);
    }

    private SourceResult parseWaporResult(
            JsonNode node,
            double tempMeanC,
            double precipCumMm,
            String irrigationMode,
            LocalDate forecastDate
    ) {
        if (node != null && "LIVE".equalsIgnoreCase(node.path("provenance").asText())
                && node.has("aeti_mm") && node.get("aeti_mm").isNumber()) {
            double aetiMm = node.path("aeti_mm").asDouble();
            double monthRatio = Math.max(0.35, Math.min(1.0, forecastDate.getMonthValue() / 11.0));
            double etPotWindow = Math.max(1.0, (480.0 + (tempMeanC - 16.0) * 24.0) * monthRatio * (91.0 / 330.0));
            double waterStress = Math.max(0.0, Math.min(1.0, 1.0 - (aetiMm / etPotWindow)));
            // Scale 90-day observed AETI to seasonal feature scale expected by the model
            double seasonalEta = aetiMm * (330.0 * monthRatio / 91.0);
            Map<String, Double> live = new LinkedHashMap<>();
            live.put("eta_mm", round2(seasonalEta));
            live.put("water_stress_idx", round3(waterStress));
            log.info("Using LIVE FAO WaPOR v3 mapset={} aeti_90d={}mm water_stress={}",
                    node.path("mapset_used").asText("unknown"), round2(aetiMm), live.get("water_stress_idx"));
            return new SourceResult(live, DataProvenance.LIVE, null);
        }
        String reason = node != null ? node.path("reason").asText("wapor_unavailable") : "wapor_missing_response";
        return new SourceResult(buildWaporFallback(tempMeanC, precipCumMm, irrigationMode, forecastDate), DataProvenance.FALLBACK, reason);
    }

    private Map<String, Double> buildNasaFallback(double lat, LocalDate forecastDate) {
        double latFactor = Math.max(0.0, Math.min(1.0, (lat - 30.0) / 5.5));
        double monthProgress = Math.min(1.0, forecastDate.getMonthValue() / 11.0);
        Map<String, Double> fallback = new LinkedHashMap<>();
        fallback.put("temp_mean_c", round2(21.5 - 3.2 * latFactor + (monthProgress - 0.5) * 2.0));
        fallback.put("precip_cum_mm", round2((220.0 + 260.0 * latFactor) * Math.max(0.45, monthProgress)));
        fallback.put("solar_rad_mj", round2(20.8 - 2.1 * latFactor));
        fallback.put("rh_mean_pct", round2(48.0 + 16.0 * latFactor));
        return fallback;
    }

    private Map<String, Double> buildSentinel2Fallback(double lat, String irrigationMode, LocalDate forecastDate) {
        double irrBoost = switch (irrigationMode != null ? irrigationMode.toUpperCase(Locale.ROOT) : "RAINFED") {
            case "DRIP" -> 0.14;
            case "MIXED" -> 0.10;
            case "SURFACE" -> 0.07;
            default -> 0.0;
        };
        double seasonFactor = Math.sin(Math.min(1.0, forecastDate.getMonthValue() / 10.0) * Math.PI * 0.65);
        double latBoost = Math.max(0.0, Math.min(0.08, (lat - 30.5) * 0.015));

        double ndviMean = Math.min(0.82, 0.34 + irrBoost + latBoost + 0.08 * seasonFactor);
        double ndviPeak = Math.min(0.89, ndviMean + 0.09);
        double ndwiMean = Math.min(0.35, -0.08 + irrBoost * 1.1 + 0.05 * seasonFactor);

        Map<String, Double> s2 = new LinkedHashMap<>();
        s2.put("ndvi_mean", round3(ndviMean));
        s2.put("ndvi_peak", round3(ndviPeak));
        s2.put("ndwi_mean", round3(ndwiMean));
        return s2;
    }

    private Map<String, Double> buildWaporFallback(double tempMeanC, double precipCumMm, String irrigationMode, LocalDate forecastDate) {
        double monthRatio = Math.max(0.35, Math.min(1.0, forecastDate.getMonthValue() / 11.0));
        double irrSupplyMm = switch (irrigationMode != null ? irrigationMode.toUpperCase(Locale.ROOT) : "RAINFED") {
            case "DRIP" -> 340.0 * monthRatio;
            case "MIXED" -> 240.0 * monthRatio;
            case "SURFACE" -> 210.0 * monthRatio;
            default -> 0.0;
        };
        double etPotential = (480.0 + (tempMeanC - 16.0) * 24.0) * monthRatio;
        double etaMm = Math.min(etPotential, (precipCumMm * 0.72) + irrSupplyMm * 0.85);
        double waterStressIdx = Math.max(0.0, Math.min(1.0, 1.0 - (etaMm / Math.max(1.0, etPotential))));

        Map<String, Double> wapor = new LinkedHashMap<>();
        wapor.put("eta_mm", round2(etaMm));
        wapor.put("water_stress_idx", round3(waterStressIdx));
        return wapor;
    }

    private SourceResult cacheAndReturnFallback(String cacheKey, String source, Map<String, Double> fallbackValues, String reason) {
        SourceResult fallback = new SourceResult(fallbackValues, DataProvenance.FALLBACK, reason);
        writeCache(cacheKey, source, fallback);
        return fallback;
    }

    private String buildCacheKey(String source, double lat, double lon, String startDate, String endDate) {
        return String.format(Locale.US, "%s|%.3f|%.3f|%s|%s", source, lat, lon, startDate, endDate);
    }

    private Optional<SourceResult> readCache(String cacheKey) {
        try {
            Optional<ExternalDataCacheEntry> opt = cacheRepository.findById(cacheKey);
            if (opt.isEmpty()) {
                return Optional.empty();
            }
            ExternalDataCacheEntry entry = opt.get();
            if (entry.isExpired(Instant.now())) {
                return Optional.empty();
            }
            Map<String, Double> values = objectMapper.readValue(entry.getPayloadJson(), DOUBLE_MAP_TYPE);
            return Optional.of(new SourceResult(values, entry.getProvenance(), entry.getReason()));
        } catch (Exception ex) {
            log.debug("Cache read failed for key={}: {}", cacheKey, ex.getMessage());
            return Optional.empty();
        }
    }

    private void writeCache(String cacheKey, String source, SourceResult result) {
        try {
            Instant now = Instant.now();
            Duration ttl = result.provenance() == DataProvenance.LIVE ? liveCacheTtl : fallbackCacheTtl;
            String json = objectMapper.writeValueAsString(result.values());
            cacheRepository.save(new ExternalDataCacheEntry(
                    cacheKey, source, result.provenance(), json, result.reason(), now, now.plus(ttl)
            ));
        } catch (Exception ex) {
            log.debug("Cache write failed for key={}: {}", cacheKey, ex.getMessage());
        }
    }

    private double averageStrictlyBefore(JsonNode monthlyNode, int cutoffYm) {
        if (monthlyNode == null || !monthlyNode.isObject()) {
            return Double.NaN;
        }
        List<Double> vals = new ArrayList<>();
        monthlyNode.fields().forEachRemaining(entry -> {
            try {
                int ym = Integer.parseInt(entry.getKey());
                int month = ym % 100;
                double v = entry.getValue().asDouble(-999.0);
                // Ignore month 13 (annual summary) and anything >= forecastDate month (anti-leakage!)
                if (month >= 1 && month <= 12 && ym < cutoffYm && v > -900.0) {
                    vals.add(v);
                }
            } catch (NumberFormatException ignored) {
                log.trace("Ignoring non-YM NASA POWER key: {}", entry.getKey());
            }
        });
        return vals.isEmpty() ? Double.NaN : vals.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    private double sumMonthlyPrecipStrictlyBefore(JsonNode monthlyNode, int cutoffYm) {
        if (monthlyNode == null || !monthlyNode.isObject()) {
            return Double.NaN;
        }
        double totalMm = 0.0;
        int count = 0;
        var it = monthlyNode.fields();
        while (it.hasNext()) {
            var entry = it.next();
            try {
                int ym = Integer.parseInt(entry.getKey());
                int month = ym % 100;
                double mmPerDay = entry.getValue().asDouble(-999.0);
                if (month >= 1 && month <= 12 && ym < cutoffYm && mmPerDay >= 0.0) {
                    totalMm += mmPerDay * 30.4;
                    count++;
                }
            } catch (NumberFormatException ignored) {
                log.trace("Ignoring non-YM NASA POWER precip key: {}", entry.getKey());
            }
        }
        return count == 0 ? Double.NaN : totalMm;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
