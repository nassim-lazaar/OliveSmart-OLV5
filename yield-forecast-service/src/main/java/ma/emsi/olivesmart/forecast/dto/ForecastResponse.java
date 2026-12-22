package ma.emsi.olivesmart.forecast.dto;

import ma.emsi.olivesmart.forecast.domain.RequestStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ForecastResponse(
        UUID requestId,
        UUID forecastId,
        UUID parcelId,
        int campaign,
        LocalDate forecastDate,
        UUID featureSetId,
        String datasetVersion,
        String modelVersion,
        RequestStatus status,
        Double estimateKgHa,
        Double lowerKgHa,
        Double upperKgHa,
        Double confidence,
        String resultUri,
        Long durationMs,
        String disclaimer,
        String errorCode,
        Instant createdAt,
        List<ShapItem> explanations
) {
    public record ShapItem(String featureName, double shapValue) {
    }
}
