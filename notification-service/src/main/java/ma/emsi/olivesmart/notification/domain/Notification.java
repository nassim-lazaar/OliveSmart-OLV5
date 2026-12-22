package ma.emsi.olivesmart.notification.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notifications", indexes = {
        @Index(name = "idx_notifications_user_status_created", columnList = "user_id,status,created_at")
})
public class Notification {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, length = 64)
    private String userId;

    @Column(name = "parcel_id", nullable = false)
    private UUID parcelId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private NotificationType type;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private NotificationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Notification() {
    }

    public Notification(UUID id, String userId, UUID parcelId, NotificationType type, String message) {
        this.id = id != null ? id : UUID.randomUUID();
        this.userId = userId;
        this.parcelId = parcelId;
        this.type = type;
        this.message = message;
        this.status = NotificationStatus.UNREAD;
        this.createdAt = Instant.now();
    }

    @PrePersist
    void ensureDefaults() {
        if (this.id == null) {
            this.id = UUID.randomUUID();
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
        if (this.status == null) {
            this.status = NotificationStatus.UNREAD;
        }
    }

    public UUID getId() { return id; }
    public String getUserId() { return userId; }
    public UUID getParcelId() { return parcelId; }
    public NotificationType getType() { return type; }
    public String getMessage() { return message; }
    public NotificationStatus getStatus() { return status; }
    public void setStatus(NotificationStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
}
