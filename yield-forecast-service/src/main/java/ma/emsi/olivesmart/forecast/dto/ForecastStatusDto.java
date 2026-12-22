package ma.emsi.olivesmart.forecast.dto;

import ma.emsi.olivesmart.forecast.domain.RequestStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record ForecastStatusDto(
        UUID requestId,
        String jobId,
        UUID parcelId,
        int campaign,
        LocalDate forecastDate,
        UUID featureSetId,
        String datasetVersion,
        String modelVersion,
        RequestStatus status,
        Instant createdAt
) {
}
