package ma.emsi.olivesmart.forecast.domain;

import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "explanations")
public class Explanation {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "forecast_id", nullable = false)
    private Forecast forecast;

    @Column(name = "feature_name", nullable = false, length = 80)
    private String featureName;

    @Column(name = "shap_value", nullable = false)
    private double shapValue;

    protected Explanation() {
    }

    public Explanation(UUID id, Forecast forecast, String featureName, double shapValue) {
        this.id = id != null ? id : UUID.randomUUID();
        this.forecast = forecast;
        this.featureName = featureName;
        this.shapValue = shapValue;
    }

    public UUID getId() { return id; }
    public String getFeatureName() { return featureName; }
    public double getShapValue() { return shapValue; }
}
