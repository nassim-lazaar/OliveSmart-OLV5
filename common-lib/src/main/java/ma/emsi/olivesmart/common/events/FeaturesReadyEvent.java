package ma.emsi.olivesmart.common.events;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record FeaturesReadyEvent(
        String jobId,
        UUID featureSetId,
        UUID parcelId,
        int campaign,
        LocalDate forecastDate,
        int version,
        String datasetVersion,
        String traceId,
        Instant createdAt
) {
}
