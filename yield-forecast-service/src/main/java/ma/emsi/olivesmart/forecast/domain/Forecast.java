package ma.emsi.olivesmart.forecast.domain;

import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "forecasts")
public class Forecast {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false, unique = true)
    private ForecastRequest request;

    @Column(name = "estimate_kg_ha", nullable = false)
    private double estimateKgHa;

    @Column(name = "lower_kg_ha", nullable = false)
    private double lowerKgHa;

    @Column(name = "upper_kg_ha", nullable = false)
    private double upperKgHa;

    @Column(nullable = false)
    private double confidence;

    @Column(name = "result_uri", length = 255)
    private String resultUri;

    @Column(name = "duration_ms")
    private long durationMs;

    @Column(nullable = false, length = 255)
    private String disclaimer;

    @OneToMany(mappedBy = "forecast", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<Explanation> explanations = new ArrayList<>();

    protected Forecast() {
    }

    public Forecast(UUID id, ForecastRequest request, double estimateKgHa, double lowerKgHa,
                    double upperKgHa, double confidence, String resultUri, long durationMs, String disclaimer) {
        this.id = id != null ? id : UUID.randomUUID();
        this.request = request;
        this.estimateKgHa = estimateKgHa;
        this.lowerKgHa = lowerKgHa;
        this.upperKgHa = upperKgHa;
        this.confidence = confidence;
        this.resultUri = resultUri;
        this.durationMs = durationMs;
        this.disclaimer = disclaimer;
    }

    public void addExplanation(String featureName, double shapValue) {
        this.explanations.add(new Explanation(null, this, featureName, shapValue));
    }

    public UUID getId() { return id; }
    public ForecastRequest getRequest() { return request; }
    public double getEstimateKgHa() { return estimateKgHa; }
    public double getLowerKgHa() { return lowerKgHa; }
    public double getUpperKgHa() { return upperKgHa; }
    public double getConfidence() { return confidence; }
    public String getResultUri() { return resultUri; }
    public long getDurationMs() { return durationMs; }
    public String getDisclaimer() { return disclaimer; }
    public List<Explanation> getExplanations() { return explanations; }
}
