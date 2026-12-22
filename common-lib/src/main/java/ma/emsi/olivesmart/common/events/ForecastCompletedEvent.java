package ma.emsi.olivesmart.common.events;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Matches A1.5 JobCompleted contract and Sprint 2.4 forecast.completed event.
 */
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
        Instant createdAt
) {
    public record ExplanationItem(String featureName, double shapValue) {
    }
}
