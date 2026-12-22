package ma.emsi.olivesmart.notification.dto;

import ma.emsi.olivesmart.notification.domain.NotificationStatus;
import ma.emsi.olivesmart.notification.domain.NotificationType;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(
        UUID id,
        String userId,
        UUID parcelId,
        NotificationType type,
        String message,
        NotificationStatus status,
        Instant createdAt
) {
}
