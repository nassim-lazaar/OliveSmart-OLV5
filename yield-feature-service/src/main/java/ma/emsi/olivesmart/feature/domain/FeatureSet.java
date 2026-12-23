package ma.emsi.olivesmart.feature.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "feature_sets", uniqueConstraints = {
        @UniqueConstraint(name = "uk_feature_set_parcel_campaign_date_ver",
                columnNames = {"parcel_id", "campaign", "forecast_date", "version"})
})
public class FeatureSet {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "parcel_id", nullable = false)
    private UUID parcelId;

    @Column(nullable = false)
    private int campaign;

    @Column(name = "forecast_date", nullable = false)
    private LocalDate forecastDate;

    @Column(nullable = false)
    private int version;

    @Column(name = "dataset_version", nullable = false, length = 40)
    private String datasetVersion;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "featureSet", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<FeatureValue> values = new ArrayList<>();

    protected FeatureSet() {
    }

    public FeatureSet(UUID id, UUID parcelId, int campaign, LocalDate forecastDate, int version, String datasetVersion) {
        this.id = id != null ? id : UUID.randomUUID();
        this.parcelId = parcelId;
        this.campaign = campaign;
        this.forecastDate = forecastDate;
        this.version = version;
        this.datasetVersion = datasetVersion;
        this.createdAt = Instant.now();
    }

    public void addValue(String name, double value, DataSource source) {
        addValue(name, value, source, DataProvenance.PROXY);
    }

    public void addValue(String name, double value, DataSource source, DataProvenance provenance) {
        this.values.add(new FeatureValue(null, this, name, value, source, provenance));
    }

    public UUID getId() { return id; }
    public UUID getParcelId() { return parcelId; }
    public int getCampaign() { return campaign; }
    public LocalDate getForecastDate() { return forecastDate; }
    public int getVersion() { return version; }
    public String getDatasetVersion() { return datasetVersion; }
    public Instant getCreatedAt() { return createdAt; }
    public List<FeatureValue> getValues() { return values; }
}
