package ma.emsi.olivesmart.harvest.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;
import java.util.UUID;

public record HarvestRequest(
        @NotNull UUID parcelId,
        @Min(1990) @Max(2100) int campaign,
        @NotNull LocalDate harvestDate,
        @Positive double quantityKg
) {
}
