package ma.emsi.olivesmart.notification.service;

import ma.emsi.olivesmart.common.exception.AccessDeniedParcelException;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.OliveRoles;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.notification.domain.Notification;
import ma.emsi.olivesmart.notification.domain.NotificationStatus;
import ma.emsi.olivesmart.notification.domain.NotificationType;
import ma.emsi.olivesmart.notification.domain.ProcessedEvent;
import ma.emsi.olivesmart.notification.dto.NotificationResponse;
import ma.emsi.olivesmart.notification.repository.NotificationRepository;
import ma.emsi.olivesmart.notification.repository.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final ParcelGuard parcelGuard;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    public NotificationService(NotificationRepository notificationRepository,
                               ProcessedEventRepository processedEventRepository,
                               ParcelGuard parcelGuard,
                               ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.notificationRepository = notificationRepository;
        this.processedEventRepository = processedEventRepository;
        this.parcelGuard = parcelGuard;
        this.mailSenderProvider = mailSenderProvider;
    }

    @Transactional
    public void recordAlertIdempotently(String eventId, String topic, String userId,
                                        UUID parcelId, NotificationType type, String message) {
        String dedupKey = topic + ":" + eventId;
        if (processedEventRepository.existsById(dedupKey)) {
            log.info("Skipping duplicate notification event {}", dedupKey);
            return;
        }
        processedEventRepository.save(new ProcessedEvent(dedupKey, topic));

        String targetUser = (userId != null && !userId.isBlank()) ? userId : "agronomist1";
        Notification saved = notificationRepository.save(new Notification(null, targetUser, parcelId, type, message));
        log.info("Created notification {} type={} for user={} parcel={}", saved.getId(), type, targetUser, parcelId);

        sendMailBestEffort(targetUser, type, message);
    }

    public List<NotificationResponse> listMyNotifications() {
        List<Notification> list = (parcelGuard.hasRole(OliveRoles.ADMIN) || parcelGuard.hasRole(OliveRoles.AGRONOMIST))
                ? notificationRepository.findAllByOrderByCreatedAtDesc()
                : notificationRepository.findByUserIdOrderByCreatedAtDesc(parcelGuard.getCurrentUsername());
        return list.stream().map(this::toResponse).toList();
    }

    @Transactional
    public NotificationResponse markAsRead(UUID id) {
        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found: " + id));
        boolean isPrivileged = parcelGuard.hasRole(OliveRoles.ADMIN) || parcelGuard.hasRole(OliveRoles.AGRONOMIST);
        boolean isRecipient = notification.getUserId() != null
                && (notification.getUserId().equals(parcelGuard.getCurrentUsername())
                || notification.getUserId().equals(parcelGuard.getCurrentUserId()));
        if (!isPrivileged && !isRecipient) {
            throw new AccessDeniedParcelException("Not authorized to update notification " + id);
        }
        notification.setStatus(NotificationStatus.READ);
        return toResponse(notificationRepository.save(notification));
    }

    private void sendMailBestEffort(String username, NotificationType type, String body) {
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender == null) {
            return;
        }
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom("alerts@olivesmart.ma");
            msg.setTo(username.contains("@") ? username : username + "@olivesmart.ma");
            msg.setSubject("[OliveSmart OLV-5] " + type.name());
            msg.setText(body);
            sender.send(msg);
        } catch (Exception ex) {
            log.warn("SMTP delivery failed (non-fatal): {}", ex.getMessage());
        }
    }

    private NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(
                n.getId(),
                n.getUserId(),
                n.getParcelId(),
                n.getType(),
                n.getMessage(),
                n.getStatus(),
                n.getCreatedAt()
        );
    }
}
