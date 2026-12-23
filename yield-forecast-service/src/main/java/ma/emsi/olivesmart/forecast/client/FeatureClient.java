package ma.emsi.olivesmart.forecast.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

@FeignClient(name = "yield-feature-service", configuration = FeignJwtRelayConfig.class)
public interface FeatureClient {

    @PostMapping("/api/feature-sets")
    @CircuitBreaker(name = "yieldFeatureService")
    @Retry(name = "yieldFeatureService")
    FeatureSetDto assembleFeatureSet(@RequestBody FeatureSetBuildRequest request);

    record FeatureSetBuildRequest(UUID parcelId, int campaign, LocalDate forecastDate) {
    }

    record FeatureSetDto(
            UUID id,
            UUID parcelId,
            int campaign,
            LocalDate forecastDate,
            int version,
            String datasetVersion,
            Map<String, Double> featureVector,
            Map<String, String> sourceProvenance,
            Double areaHa,
            String region
    ) {
        public FeatureSetDto(
                UUID id,
                UUID parcelId,
                int campaign,
                LocalDate forecastDate,
                int version,
                String datasetVersion,
                Map<String, Double> featureVector
        ) {
            this(id, parcelId, campaign, forecastDate, version, datasetVersion, featureVector,
                    Map.of(), featureVector != null ? featureVector.get("area_ha") : null, null);
        }
    }
}
