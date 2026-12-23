package ma.emsi.olivesmart.forecast.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "forecast_requests", indexes = {
        @Index(name = "idx_forecast_requests_parcel_campaign", columnList = "parcel_id,campaign")
})
public class ForecastRequest {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "parcel_id", nullable = false)
    private UUID parcelId;

    @Column(nullable = false)
    private int campaign;

    @Column(name = "forecast_date", nullable = false)
    private LocalDate forecastDate;

    @Column(name = "feature_set_id", nullable = false)
    private UUID featureSetId;

    @Column(name = "dataset_version", nullable = false, length = 40)
    private String datasetVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RequestStatus status;

    @Column(name = "model_version", nullable = false, length = 40)
    private String modelVersion;

    @Column(name = "requested_by", nullable = false, length = 64)
    private String requestedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "error_code", length = 80)
    private String errorCode;

    @Column(name = "source_provenance_json", length = 400)
    private String sourceProvenanceJson;

    protected ForecastRequest() {
    }

    public ForecastRequest(UUID id, UUID parcelId, int campaign, LocalDate forecastDate,
                           UUID featureSetId, String datasetVersion, String modelVersion, String requestedBy) {
        this.id = id != null ? id : UUID.randomUUID();
        this.parcelId = parcelId;
        this.campaign = campaign;
        this.forecastDate = forecastDate;
        this.featureSetId = featureSetId;
        this.datasetVersion = datasetVersion;
        this.status = RequestStatus.PENDING;
        this.modelVersion = modelVersion;
        this.requestedBy = requestedBy;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getParcelId() { return parcelId; }
    public int getCampaign() { return campaign; }
    public LocalDate getForecastDate() { return forecastDate; }
    public UUID getFeatureSetId() { return featureSetId; }
    public String getDatasetVersion() { return datasetVersion; }
    public RequestStatus getStatus() { return status; }
    public void setStatus(RequestStatus status) { this.status = status; }
    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }
    public String getRequestedBy() { return requestedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getSourceProvenanceJson() { return sourceProvenanceJson; }
    public void setSourceProvenanceJson(String sourceProvenanceJson) { this.sourceProvenanceJson = sourceProvenanceJson; }
}
