package ma.emsi.olivesmart.farm.domain;

import jakarta.persistence.*;
import org.locationtech.jts.geom.Polygon;

import java.util.UUID;

@Entity
@Table(name = "parcels", indexes = {
        @Index(name = "idx_parcels_farm_id", columnList = "farm_id")
})
public class Parcel {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "farm_id", nullable = false)
    private Farm farm;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "area_ha", nullable = false)
    private double areaHa;

    @Column(columnDefinition = "geometry(Polygon,4326)")
    private Polygon geometry;

    @Column(nullable = false, length = 80)
    private String variety;

    @Column(name = "age_years", nullable = false)
    private int ageYears;

    @Enumerated(EnumType.STRING)
    @Column(name = "irrigation_mode", nullable = false, length = 20)
    private IrrigationMode irrigationMode;

    @Column(name = "tree_count", nullable = false)
    private int treeCount;

    protected Parcel() {
    }

    public Parcel(UUID id, Farm farm, String name, double areaHa, Polygon geometry,
                  String variety, int ageYears, IrrigationMode irrigationMode, int treeCount) {
        this.id = id != null ? id : UUID.randomUUID();
        this.farm = farm;
        this.name = name;
        this.areaHa = areaHa;
        this.geometry = geometry;
        this.variety = variety;
        this.ageYears = ageYears;
        this.irrigationMode = irrigationMode;
        this.treeCount = treeCount;
    }

    @PrePersist
    void ensureId() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
    }

    public UUID getId() { return id; }
    public Farm getFarm() { return farm; }
    public void setFarm(Farm farm) { this.farm = farm; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public double getAreaHa() { return areaHa; }
    public void setAreaHa(double areaHa) { this.areaHa = areaHa; }
    public Polygon getGeometry() { return geometry; }
    public void setGeometry(Polygon geometry) { this.geometry = geometry; }
    public String getVariety() { return variety; }
    public void setVariety(String variety) { this.variety = variety; }
    public int getAgeYears() { return ageYears; }
    public void setAgeYears(int ageYears) { this.ageYears = ageYears; }
    public IrrigationMode getIrrigationMode() { return irrigationMode; }
    public void setIrrigationMode(IrrigationMode irrigationMode) { this.irrigationMode = irrigationMode; }
    public int getTreeCount() { return treeCount; }
    public void setTreeCount(int treeCount) { this.treeCount = treeCount; }
}
