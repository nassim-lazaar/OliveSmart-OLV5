package ma.emsi.olivesmart.forecast.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.UUID;

public record ForecastRequestDto(
        @NotNull UUID parcelId,
        @Min(1990) @Max(2100) int campaign,
        @NotNull LocalDate forecastDate,
        String modelVersion
) {
}
