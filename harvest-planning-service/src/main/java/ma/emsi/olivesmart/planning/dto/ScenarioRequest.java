package ma.emsi.olivesmart.planning.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ScenarioRequest(
        @Min(1990) @Max(2100) int campaign,
        @NotEmpty @Valid List<ParcelForecastInput> parcels
) {
    public record ParcelForecastInput(
            @NotNull UUID parcelId,
            String region,
            @Positive double areaHa,
            @Positive double estimateKgHa,
            Double lowerKgHa,
            Double upperKgHa,
            LocalDate plannedDate
    ) {
    }
}
