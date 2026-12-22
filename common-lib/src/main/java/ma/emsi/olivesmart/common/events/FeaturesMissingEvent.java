package ma.emsi.olivesmart.common.events;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record FeaturesMissingEvent(
        String jobId,
        UUID parcelId,
        int campaign,
        LocalDate forecastDate,
        List<String> missingSources,
        String requestedBy,
        String traceId,
        Instant createdAt
) {
}
