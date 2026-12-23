package ma.emsi.olivesmart.common.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Matches A1.5 JobCompleted contract and Sprint 2.4 forecast.completed event.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ForecastCompletedEvent(
        String jobId,
        String status,
        UUID requestId,
        UUID parcelId,
        int campaign,
        String resultUri,
        Double estimateKgHa,
        Double lowerKgHa,
        Double upperKgHa,
        Double confidence,
        List<ExplanationItem> explanations,
        Map<String, Object> metrics,
        String modelVersion,
        String datasetVersion,
        long durationMs,
        String errorCode,
        String requestedBy,
        String traceId,
        Instant createdAt,
        Double areaHa,
        String region
) {
    public ForecastCompletedEvent(
            String jobId,
            String status,
            UUID requestId,
            UUID parcelId,
            int campaign,
            String resultUri,
            Double estimateKgHa,
            Double lowerKgHa,
            Double upperKgHa,
            Double confidence,
            List<ExplanationItem> explanations,
            Map<String, Object> metrics,
            String modelVersion,
            String datasetVersion,
            long durationMs,
            String errorCode,
            String requestedBy,
            String traceId,
            Instant createdAt
    ) {
        this(jobId, status, requestId, parcelId, campaign, resultUri, estimateKgHa, lowerKgHa, upperKgHa,
                confidence, explanations, metrics, modelVersion, datasetVersion, durationMs, errorCode,
                requestedBy, traceId, createdAt, null, null);
    }

    public record ExplanationItem(String featureName, double shapValue) {
    }
}
