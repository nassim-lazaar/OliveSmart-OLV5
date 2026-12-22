package ma.emsi.olivesmart.planning.domain;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "harvest_plans", indexes = {
        @Index(name = "idx_harvest_plans_campaign_parcel", columnList = "campaign,parcel_id")
})
public class HarvestPlan {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "scenario_id", nullable = false)
    private Scenario scenario;

    @Column(nullable = false)
    private int campaign;

    @Column(name = "parcel_id", nullable = false)
    private UUID parcelId;

    @Column(length = 80)
    private String region;

    @Column(name = "area_ha", nullable = false)
    private double areaHa;

    @Column(name = "planned_date", nullable = false)
    private LocalDate plannedDate;

    @Column(name = "expected_kg", nullable = false)
    private double expectedKg;

    @Column(name = "actual_kg")
    private Double actualKg;

    @Column(name = "gap_pct")
    private Double gapPct;

    protected HarvestPlan() {
    }

    public HarvestPlan(UUID id, Scenario scenario, int campaign, UUID parcelId, String region,
                       double areaHa, LocalDate plannedDate, double expectedKg) {
        this.id = id != null ? id : UUID.randomUUID();
        this.scenario = scenario;
        this.campaign = campaign;
        this.parcelId = parcelId;
        this.region = region;
        this.areaHa = areaHa;
        this.plannedDate = plannedDate;
        this.expectedKg = expectedKg;
    }

    public UUID getId() { return id; }
    public Scenario getScenario() { return scenario; }
    public int getCampaign() { return campaign; }
    public UUID getParcelId() { return parcelId; }
    public String getRegion() { return region; }
    public double getAreaHa() { return areaHa; }
    public LocalDate getPlannedDate() { return plannedDate; }
    public double getExpectedKg() { return expectedKg; }
    public void setExpectedKg(double expectedKg) { this.expectedKg = expectedKg; }
    public Double getActualKg() { return actualKg; }
    public void setActualKg(Double actualKg) { this.actualKg = actualKg; }
    public Double getGapPct() { return gapPct; }
    public void setGapPct(Double gapPct) { this.gapPct = gapPct; }
}
