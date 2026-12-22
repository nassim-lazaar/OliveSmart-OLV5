package ma.emsi.olivesmart.common.events;

import java.time.Instant;
import java.util.UUID;

public record PlanGapDetectedEvent(
        String jobId,
        UUID planId,
        UUID parcelId,
        int campaign,
        String scenarioType,
        double expectedKg,
        double actualKg,
        double gapPct,
        String userId,
        String traceId,
        Instant createdAt
) {
}
