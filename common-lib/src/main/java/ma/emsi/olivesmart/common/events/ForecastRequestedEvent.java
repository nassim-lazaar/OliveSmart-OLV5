package ma.emsi.olivesmart.common.events;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Matches A1.5 JobRequested contract and Sprint 2.4 forecast.requested event.
 */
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
        Instant createdAt
) {
}
