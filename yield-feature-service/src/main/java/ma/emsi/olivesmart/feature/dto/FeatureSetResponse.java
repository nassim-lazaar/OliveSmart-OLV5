package ma.emsi.olivesmart.feature.dto;

import ma.emsi.olivesmart.feature.domain.DataSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record FeatureSetResponse(
        UUID id,
        UUID parcelId,
        int campaign,
        LocalDate forecastDate,
        int version,
        String datasetVersion,
        Instant createdAt,
        Map<String, Double> featureVector,
        List<FeatureItem> items
) {
    public record FeatureItem(String name, double value, DataSource source) {
    }
}
