package ma.emsi.olivesmart.planning.domain;

import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "scenarios", uniqueConstraints = {
        @UniqueConstraint(name = "uk_scenario_campaign_type", columnNames = {"campaign", "type"})
})
public class Scenario {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(nullable = false)
    private int campaign;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ScenarioType type;

    @Column(name = "total_kg", nullable = false)
    private double totalKg;

    @Column(name = "labor_needs", nullable = false)
    private int laborNeeds;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String logistics;

    @OneToMany(mappedBy = "scenario", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<HarvestPlan> plans = new ArrayList<>();

    protected Scenario() {
    }

    public Scenario(UUID id, int campaign, ScenarioType type, double totalKg, int laborNeeds, String logistics) {
        this.id = id != null ? id : UUID.randomUUID();
        this.campaign = campaign;
        this.type = type;
        this.totalKg = totalKg;
        this.laborNeeds = laborNeeds;
        this.logistics = logistics;
    }

    public UUID getId() { return id; }
    public int getCampaign() { return campaign; }
    public ScenarioType getType() { return type; }
    public double getTotalKg() { return totalKg; }
    public void setTotalKg(double totalKg) { this.totalKg = totalKg; }
    public int getLaborNeeds() { return laborNeeds; }
    public void setLaborNeeds(int laborNeeds) { this.laborNeeds = laborNeeds; }
    public String getLogistics() { return logistics; }
    public void setLogistics(String logistics) { this.logistics = logistics; }
    public List<HarvestPlan> getPlans() { return plans; }
}
