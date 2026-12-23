package ma.emsi.olivesmart.feature.domain;

import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "feature_values")
public class FeatureValue {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "feature_set_id", nullable = false)
    private FeatureSet featureSet;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false)
    private double value;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DataSource source;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DataProvenance provenance = DataProvenance.PROXY;

    protected FeatureValue() {
    }

    public FeatureValue(UUID id, FeatureSet featureSet, String name, double value, DataSource source) {
        this(id, featureSet, name, value, source, DataProvenance.PROXY);
    }

    public FeatureValue(UUID id, FeatureSet featureSet, String name, double value, DataSource source, DataProvenance provenance) {
        this.id = id != null ? id : UUID.randomUUID();
        this.featureSet = featureSet;
        this.name = name;
        this.value = value;
        this.source = source;
        this.provenance = provenance != null ? provenance : DataProvenance.PROXY;
    }

    public UUID getId() { return id; }
    public FeatureSet getFeatureSet() { return featureSet; }
    public String getName() { return name; }
    public double getValue() { return value; }
    public DataSource getSource() { return source; }
    public DataProvenance getProvenance() { return provenance; }
}
