package ma.emsi.olivesmart.feature.service;

import feign.FeignException;
import ma.emsi.olivesmart.common.events.FeaturesMissingEvent;
import ma.emsi.olivesmart.common.events.FeaturesReadyEvent;
import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.feature.client.ExternalDataClient;
import ma.emsi.olivesmart.feature.client.FarmClient;
import ma.emsi.olivesmart.feature.client.HarvestClient;
import ma.emsi.olivesmart.feature.domain.DataProvenance;
import ma.emsi.olivesmart.feature.domain.DataSource;
import ma.emsi.olivesmart.feature.domain.FeatureSet;
import ma.emsi.olivesmart.feature.domain.FeatureValue;
import ma.emsi.olivesmart.feature.dto.FeatureSetRequest;
import ma.emsi.olivesmart.feature.dto.FeatureSetResponse;
import ma.emsi.olivesmart.feature.messaging.FeaturePublisher;
import ma.emsi.olivesmart.feature.repository.FeatureSetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Assembles versioned parcel x campaign feature vectors while strictly enforcing
 * temporal anti-leakage (all observations strictly before forecastDate — BNF6).
 */
@Service
@Transactional(readOnly = true)
public class FeatureAssembler {

    private static final Logger log = LoggerFactory.getLogger(FeatureAssembler.class);

    private final FeatureSetRepository featureSetRepository;
    private final FarmClient farmClient;
    private final HarvestClient harvestClient;
    private final ExternalDataClient externalDataClient;
    private final FeaturePublisher featurePublisher;
    private final ParcelGuard parcelGuard;
    private final String datasetVersion;

    public FeatureAssembler(
            FeatureSetRepository featureSetRepository,
            FarmClient farmClient,
            HarvestClient harvestClient,
            ExternalDataClient externalDataClient,
            FeaturePublisher featurePublisher,
            ParcelGuard parcelGuard,
            @Value("${olivesmart.external.dataset-version:olv5-morocco-realclimate-sim-v2.0}") String datasetVersion
    ) {
        this.featureSetRepository = featureSetRepository;
        this.farmClient = farmClient;
        this.harvestClient = harvestClient;
        this.externalDataClient = externalDataClient;
        this.featurePublisher = featurePublisher;
        this.parcelGuard = parcelGuard;
        this.datasetVersion = datasetVersion;
    }

    @Transactional
    public FeatureSetResponse assembleFeatureSet(FeatureSetRequest request) {
        parcelGuard.assertCanAccessParcel(request.parcelId());

        // Typical Moroccan olive harvest occurs around November 15 of campaign year
        LocalDate nominalHarvestDate = LocalDate.of(request.campaign(), 11, 15);
        if (request.forecastDate().isAfter(nominalHarvestDate)) {
            throw new BusinessRuleException(
                    "Temporal leakage prevented: forecastDate (" + request.forecastDate() +
                    ") cannot be after campaign harvest date (" + nominalHarvestDate + ")"
            );
        }

        FarmClient.ParcelDto parcel;
        try {
            parcel = farmClient.getParcel(request.parcelId());
        } catch (FeignException.NotFound ex) {
            throw new ResourceNotFoundException("Parcel not found: " + request.parcelId());
        }

        List<String> missingSources = new ArrayList<>();
        if (parcel.areaHa() <= 0 || parcel.treeCount() <= 0) {
            missingSources.add("FARM");
        }

        // Strict anti-leakage historical harvests: only validated harvests with campaign < request.campaign & date < forecastDate
        List<HarvestClient.HarvestDto> pastHarvests = Collections.emptyList();
        try {
            pastHarvests = harvestClient.getHarvestsByParcel(request.parcelId()).stream()
                    .filter(h -> "VALIDATED".equalsIgnoreCase(h.status()))
                    .filter(h -> h.campaign() < request.campaign() && h.harvestDate().isBefore(request.forecastDate()))
                    .sorted(Comparator.comparingInt(HarvestClient.HarvestDto::campaign).reversed())
                    .toList();
        } catch (Exception ex) {
            log.warn("Could not fetch past harvests for parcel {}: {}", request.parcelId(), ex.getMessage());
        }

        ExternalDataClient.SourceResult climateRes = externalDataClient.fetchNasaPowerClimateWithProvenance(
                parcel.centroidLat(), parcel.centroidLon(), request.campaign(), request.forecastDate()
        );
        Map<String, Double> climate = climateRes.values();

        ExternalDataClient.EarthObsResult eoRes = externalDataClient.fetchEarthObservations(
                parcel.centroidLat(),
                parcel.centroidLon(),
                climate.getOrDefault("temp_mean_c", 19.0),
                climate.getOrDefault("precip_cum_mm", 300.0),
                parcel.irrigationMode(),
                request.forecastDate()
        );
        ExternalDataClient.SourceResult s2Res = eoRes.sentinel2();
        ExternalDataClient.SourceResult waporRes = eoRes.wapor();

        if (!missingSources.isEmpty()) {
            featurePublisher.publishFeaturesMissing(new FeaturesMissingEvent(
                    "feat-miss-" + UUID.randomUUID(),
                    request.parcelId(),
                    request.campaign(),
                    request.forecastDate(),
                    missingSources,
                    parcelGuard.getCurrentUsername(),
                    MDC.get("traceId"),
                    Instant.now()
            ));
            throw new BusinessRuleException("Missing mandatory feature sources: " + missingSources);
        }

        int nextVersion = featureSetRepository
                .findTopByParcelIdAndCampaignAndForecastDateOrderByVersionDesc(
                        request.parcelId(), request.campaign(), request.forecastDate()
                )
                .map(fs -> fs.getVersion() + 1)
                .orElse(1);

        FeatureSet featureSet = new FeatureSet(
                null,
                request.parcelId(),
                request.campaign(),
                request.forecastDate(),
                nextVersion,
                datasetVersion
        );

        // Temporal horizon feature (6m / 3m / 1m before harvest)
        long monthsBeforeHarvest = Math.max(0, ChronoUnit.MONTHS.between(request.forecastDate(), nominalHarvestDate));
        featureSet.addValue("months_before_harvest", (double) monthsBeforeHarvest, DataSource.FARM, DataProvenance.LIVE);

        // Farm & parcel features
        featureSet.addValue("area_ha", parcel.areaHa(), DataSource.FARM, DataProvenance.LIVE);
        featureSet.addValue("age_years", parcel.ageYears(), DataSource.FARM, DataProvenance.LIVE);
        featureSet.addValue("tree_count", parcel.treeCount(), DataSource.FARM, DataProvenance.LIVE);
        featureSet.addValue("tree_density", parcel.treeDensityPerHa(), DataSource.FARM, DataProvenance.LIVE);
        featureSet.addValue("irrigation_encoded", encodeIrrigation(parcel.irrigationMode()), DataSource.FARM, DataProvenance.LIVE);
        featureSet.addValue("variety_encoded", encodeVariety(parcel.variety()), DataSource.FARM, DataProvenance.LIVE);
        featureSet.addValue("latitude", parcel.centroidLat(), DataSource.FARM, DataProvenance.LIVE);
        featureSet.addValue("longitude", parcel.centroidLon(), DataSource.FARM, DataProvenance.LIVE);

        // Historical yield & alternate bearing (alternance) features (strictly past!)
        double prevYield = pastHarvests.isEmpty() ? 0.0 : pastHarvests.get(0).yieldKgHa();
        double avgHistYield = pastHarvests.isEmpty()
                ? 0.0
                : pastHarvests.stream().mapToDouble(HarvestClient.HarvestDto::yieldKgHa).average().orElse(0.0);
        double hasHistory = pastHarvests.isEmpty() ? 0.0 : 1.0;
        double alternateBearingIdx = (pastHarvests.size() >= 2 && avgHistYield > 0)
                ? (prevYield - avgHistYield) / avgHistYield
                : 0.0;

        DataProvenance histProv = pastHarvests.isEmpty() ? DataProvenance.PROXY : DataProvenance.LIVE;
        featureSet.addValue("has_past_harvest", hasHistory, DataSource.FARM, histProv);
        featureSet.addValue("prev_yield_kg_ha", round2(prevYield), DataSource.FARM, histProv);
        featureSet.addValue("avg_hist_yield_kg_ha", round2(avgHistYield), DataSource.FARM, histProv);
        featureSet.addValue("alternate_bearing_idx", round3(alternateBearingIdx), DataSource.FARM, DataProvenance.PROXY);

        // NASA POWER climate features (LIVE or FALLBACK explicitly recorded)
        climate.forEach((k, v) -> featureSet.addValue(k, v, DataSource.NASA_POWER, climateRes.provenance()));

        // Sentinel-2 vegetation features (LIVE COG read or FALLBACK explicitly recorded)
        s2Res.values().forEach((k, v) -> featureSet.addValue(k, v, DataSource.SENTINEL2, s2Res.provenance()));

        // FAO WaPOR v3 evapotranspiration features (LIVE COG read or FALLBACK explicitly recorded)
        waporRes.values().forEach((k, v) -> featureSet.addValue(k, v, DataSource.WAPOR, waporRes.provenance()));

        // Heuristic agronomic disease risk proxy from humidity + temperature
        double rh = climate.getOrDefault("rh_mean_pct", 55.0);
        double temp = climate.getOrDefault("temp_mean_c", 19.0);
        double diseaseRisk = Math.max(0.0, Math.min(1.0, ((rh - 45.0) / 50.0) * (temp >= 14 && temp <= 24 ? 1.0 : 0.5)));
        featureSet.addValue("disease_risk_score", round3(diseaseRisk), DataSource.FARM, DataProvenance.PROXY);

        FeatureSet saved = featureSetRepository.save(featureSet);

        featurePublisher.publishFeaturesReady(new FeaturesReadyEvent(
                "feat-ready-" + saved.getId(),
                saved.getId(),
                saved.getParcelId(),
                saved.getCampaign(),
                saved.getForecastDate(),
                saved.getVersion(),
                saved.getDatasetVersion(),
                MDC.get("traceId"),
                Instant.now()
        ));

        return toResponse(saved, parcel.region());
    }

    public FeatureSetResponse getLatestFeatureSet(UUID parcelId, LocalDate forecastDate) {
        parcelGuard.assertCanAccessParcel(parcelId);
        FeatureSet fs = featureSetRepository.findTopByParcelIdAndForecastDateOrderByVersionDesc(parcelId, forecastDate)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No feature set found for parcel=" + parcelId + " forecastDate=" + forecastDate));
        return toResponse(fs);
    }

    public FeatureSetResponse getById(UUID id) {
        FeatureSet fs = featureSetRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("FeatureSet not found: " + id));
        parcelGuard.assertCanAccessParcel(fs.getParcelId());
        return toResponse(fs);
    }

    public List<FeatureSetResponse> listByParcel(UUID parcelId) {
        if (parcelId != null) {
            parcelGuard.assertCanAccessParcel(parcelId);
            return featureSetRepository.findByParcelIdOrderByCreatedAtDesc(parcelId).stream()
                    .map(this::toResponse).toList();
        }
        return featureSetRepository.findAll().stream()
                .filter(fs -> parcelGuard.canAccessParcel(fs.getParcelId()))
                .map(this::toResponse)
                .toList();
    }

    public String exportCsv() {
        List<FeatureSet> all = featureSetRepository.findAll();
        Set<String> cols = new LinkedHashSet<>();
        for (FeatureSet fs : all) {
            for (FeatureValue fv : fs.getValues()) {
                cols.add(fv.getName());
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("feature_set_id,parcel_id,campaign,forecast_date,version,dataset_version");
        for (String col : cols) {
            sb.append(',').append(col);
        }
        sb.append('\n');

        for (FeatureSet fs : all) {
            Map<String, Double> map = new HashMap<>();
            for (FeatureValue fv : fs.getValues()) {
                map.put(fv.getName(), fv.getValue());
            }
            sb.append(fs.getId()).append(',')
              .append(fs.getParcelId()).append(',')
              .append(fs.getCampaign()).append(',')
              .append(fs.getForecastDate()).append(',')
              .append(fs.getVersion()).append(',')
              .append(fs.getDatasetVersion());
            for (String col : cols) {
                sb.append(',').append(map.getOrDefault(col, 0.0));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private FeatureSetResponse toResponse(FeatureSet fs) {
        return toResponse(fs, null);
    }

    private FeatureSetResponse toResponse(FeatureSet fs, String region) {
        Map<String, Double> vector = new LinkedHashMap<>();
        List<FeatureSetResponse.FeatureItem> items = new ArrayList<>();
        Map<String, DataProvenance> sourceProvenance = new LinkedHashMap<>();
        for (FeatureValue fv : fs.getValues()) {
            vector.put(fv.getName(), fv.getValue());
            DataProvenance prov = fv.getProvenance() != null ? fv.getProvenance() : DataProvenance.PROXY;
            items.add(new FeatureSetResponse.FeatureItem(fv.getName(), fv.getValue(), fv.getSource(), prov));
            sourceProvenance.merge(fv.getSource().name(), prov, FeatureAssembler::combineProvenance);
        }
        return new FeatureSetResponse(
                fs.getId(),
                fs.getParcelId(),
                fs.getCampaign(),
                fs.getForecastDate(),
                fs.getVersion(),
                fs.getDatasetVersion(),
                fs.getCreatedAt(),
                vector,
                items,
                sourceProvenance,
                vector.get("area_ha"),
                region
        );
    }

    private static DataProvenance combineProvenance(DataProvenance existing, DataProvenance candidate) {
        if (existing == DataProvenance.LIVE || candidate == DataProvenance.LIVE) {
            return DataProvenance.LIVE;
        }
        if (existing == DataProvenance.FALLBACK || candidate == DataProvenance.FALLBACK) {
            return DataProvenance.FALLBACK;
        }
        return DataProvenance.PROXY;
    }

    private double encodeIrrigation(String mode) {
        if (mode == null) return 0.0;
        return switch (mode.toUpperCase()) {
            case "DRIP" -> 3.0;
            case "MIXED" -> 2.0;
            case "SURFACE" -> 1.0;
            default -> 0.0;
        };
    }

    private double encodeVariety(String variety) {
        if (variety == null) return 0.0;
        String v = variety.toLowerCase();
        if (v.contains("picholine")) return 1.0;
        if (v.contains("haouzia")) return 2.0;
        if (v.contains("menara")) return 3.0;
        if (v.contains("arbequina")) return 4.0;
        return 0.0;
    }

    private double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }
}
