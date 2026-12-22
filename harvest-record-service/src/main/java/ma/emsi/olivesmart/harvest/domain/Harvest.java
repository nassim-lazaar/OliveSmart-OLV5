package ma.emsi.olivesmart.harvest.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "harvests", indexes = {
        @Index(name = "idx_harvests_parcel_campaign", columnList = "parcel_id,campaign")
})
public class Harvest {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "parcel_id", nullable = false)
    private UUID parcelId;

    @Column(nullable = false)
    private int campaign;

    @Column(name = "harvest_date", nullable = false)
    private LocalDate harvestDate;

    @Column(name = "quantity_kg", nullable = false)
    private double quantityKg;

    @Column(name = "area_ha", nullable = false)
    private double areaHa;

    @Column(name = "yield_kg_ha", nullable = false)
    private double yieldKgHa;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private HarvestStatus status;

    @Column(name = "declared_by", nullable = false, length = 64)
    private String declaredBy;

    @Column(name = "validated_at")
    private Instant validatedAt;

    @Column(name = "rejection_reason", length = 255)
    private String rejectionReason;

    protected Harvest() {
    }

    public Harvest(UUID id, UUID parcelId, int campaign, LocalDate harvestDate,
                   double quantityKg, double areaHa, double yieldKgHa,
                   HarvestStatus status, String declaredBy, Instant validatedAt) {
        this.id = id != null ? id : UUID.randomUUID();
        this.parcelId = parcelId;
        this.campaign = campaign;
        this.harvestDate = harvestDate;
        this.quantityKg = quantityKg;
        this.areaHa = areaHa;
        this.yieldKgHa = yieldKgHa;
        this.status = status;
        this.declaredBy = declaredBy;
        this.validatedAt = validatedAt;
    }

    @PrePersist
    void ensureId() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
    }

    public UUID getId() { return id; }
    public UUID getParcelId() { return parcelId; }
    public int getCampaign() { return campaign; }
    public LocalDate getHarvestDate() { return harvestDate; }
    public double getQuantityKg() { return quantityKg; }
    public double getAreaHa() { return areaHa; }
    public double getYieldKgHa() { return yieldKgHa; }
    public HarvestStatus getStatus() { return status; }
    public void setStatus(HarvestStatus status) { this.status = status; }
    public String getDeclaredBy() { return declaredBy; }
    public Instant getValidatedAt() { return validatedAt; }
    public void setValidatedAt(Instant validatedAt) { this.validatedAt = validatedAt; }
    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }
}
