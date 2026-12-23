package ma.emsi.olivesmart.feature.dto;

import ma.emsi.olivesmart.feature.domain.DataProvenance;
import ma.emsi.olivesmart.feature.domain.DataSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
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
        List<FeatureItem> items,
        Map<String, DataProvenance> sourceProvenance,
        Double areaHa,
        String region
) {
    public FeatureSetResponse(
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
        this(id, parcelId, campaign, forecastDate, version, datasetVersion, createdAt, featureVector, items,
                Collections.emptyMap(), featureVector != null ? featureVector.get("area_ha") : null, null);
    }

    public record FeatureItem(String name, double value, DataSource source, DataProvenance provenance) {
        public FeatureItem(String name, double value, DataSource source) {
            this(name, value, source, DataProvenance.PROXY);
        }
    }
}
