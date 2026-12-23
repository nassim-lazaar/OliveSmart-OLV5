package ma.emsi.olivesmart.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Matches A1.5 JobRequested contract and Sprint 2.4 forecast.requested event.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ForecastRequestedEvent(
        String jobId,
        String projectType,
        UUID requestId,
        UUID parcelId,
        int campaign,
        LocalDate forecastDate,
        UUID featureSetId,
        String datasetVersion,
        List<String> inputUris,
        Map<String, Double> features,
        String modelVersion,
        String requestedBy,
        String traceId,
        Instant createdAt,
        Double areaHa,
        String region
) {
    public ForecastRequestedEvent(
            String jobId,
            String projectType,
            UUID requestId,
            UUID parcelId,
            int campaign,
            LocalDate forecastDate,
            UUID featureSetId,
            String datasetVersion,
            List<String> inputUris,
            Map<String, Double> features,
            String modelVersion,
            String requestedBy,
            String traceId,
            Instant createdAt
    ) {
        this(jobId, projectType, requestId, parcelId, campaign, forecastDate, featureSetId, datasetVersion,
                inputUris, features, modelVersion, requestedBy, traceId, createdAt,
                features != null ? features.get("area_ha") : null, null);
    }
}
