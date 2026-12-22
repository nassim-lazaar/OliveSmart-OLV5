package ma.emsi.olivesmart.farm.domain;

import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "farms", indexes = {
        @Index(name = "idx_farms_owner_id", columnList = "owner_id")
})
public class Farm {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 80)
    private String region;

    @Column(name = "owner_id", nullable = false, length = 64)
    private String ownerId;

    protected Farm() {
    }

    public Farm(UUID id, String name, String region, String ownerId) {
        this.id = id != null ? id : UUID.randomUUID();
        this.name = name;
        this.region = region;
        this.ownerId = ownerId;
    }

    @PrePersist
    void ensureId() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
}
