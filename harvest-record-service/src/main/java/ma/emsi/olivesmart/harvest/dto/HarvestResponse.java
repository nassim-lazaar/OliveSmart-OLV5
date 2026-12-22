package ma.emsi.olivesmart.harvest.dto;

import ma.emsi.olivesmart.harvest.domain.HarvestStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record HarvestResponse(
        UUID id,
        UUID parcelId,
        int campaign,
        LocalDate harvestDate,
        double quantityKg,
        double areaHa,
        double yieldKgHa,
        HarvestStatus status,
        String declaredBy,
        Instant validatedAt,
        String rejectionReason
) {
}
