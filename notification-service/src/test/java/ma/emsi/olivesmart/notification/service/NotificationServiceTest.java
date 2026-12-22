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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private ProcessedEventRepository processedEventRepository;
    @Mock private ParcelGuard parcelGuard;
    @Mock private ObjectProvider<JavaMailSender> mailSenderProvider;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(notificationRepository, processedEventRepository, parcelGuard, mailSenderProvider);
    }

    @Test
    void recordsAlertIdempotentlyAndHandlesDuplicate() {
        UUID parcelId = UUID.randomUUID();
        when(processedEventRepository.existsById("forecast.completed:e1")).thenReturn(true);
        service.recordAlertIdempotently("e1", "forecast.completed", "farmer1", parcelId, NotificationType.FORECAST_READY, "hi");
        verify(notificationRepository, never()).save(any());

        when(processedEventRepository.existsById("forecast.completed:e2")).thenReturn(false);
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mailSenderProvider.getIfAvailable()).thenReturn(null);
        service.recordAlertIdempotently("e2", "forecast.completed", "", parcelId, NotificationType.FORECAST_READY, "ready");
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(notificationRepository).save(any(Notification.class));
    }

    @Test
    void listsNotificationsScopedByRoleAndEnforcesOwnershipOnMarkRead() {
        UUID id = UUID.randomUUID();
        Notification n = new Notification(id, "farmer1", UUID.randomUUID(), NotificationType.PLAN_GAP, "gap");

        when(parcelGuard.hasRole(OliveRoles.ADMIN)).thenReturn(true);
        when(notificationRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(n));
        assertEquals(1, service.listMyNotifications().size());

        when(parcelGuard.hasRole(OliveRoles.ADMIN)).thenReturn(false);
        when(parcelGuard.hasRole(OliveRoles.AGRONOMIST)).thenReturn(false);
        when(parcelGuard.getCurrentUsername()).thenReturn("farmer1");
        when(notificationRepository.findByUserIdOrderByCreatedAtDesc("farmer1")).thenReturn(List.of(n));
        assertEquals(1, service.listMyNotifications().size());

        when(notificationRepository.findById(id)).thenReturn(Optional.of(n));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> inv.getArgument(0));
        NotificationResponse read = service.markAsRead(id);
        assertEquals(NotificationStatus.READ, read.status());

        when(parcelGuard.getCurrentUsername()).thenReturn("other");
        when(parcelGuard.getCurrentUserId()).thenReturn("sub-other");
        assertThrows(AccessDeniedParcelException.class, () -> service.markAsRead(id));
        assertThrows(ResourceNotFoundException.class, () -> service.markAsRead(UUID.randomUUID()));
    }
}
