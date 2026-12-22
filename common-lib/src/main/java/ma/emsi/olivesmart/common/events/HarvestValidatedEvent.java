package ma.emsi.olivesmart.common.events;

import java.time.Instant;
import java.util.UUID;

public record HarvestValidatedEvent(
        String jobId,
        UUID harvestId,
        UUID parcelId,
        int campaign,
        double quantityKg,
        double areaHa,
        double yieldKgHa,
        String validatedBy,
        String traceId,
        Instant createdAt
) {
}
