package ma.emsi.olivesmart.notification.controller;

import ma.emsi.olivesmart.notification.domain.NotificationStatus;
import ma.emsi.olivesmart.notification.domain.NotificationType;
import ma.emsi.olivesmart.notification.dto.NotificationResponse;
import ma.emsi.olivesmart.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotifControllerTest {

    @Mock private NotificationService service;
    @InjectMocks private NotifController controller;

    @Test
    void delegatesListAndMarkAsRead() {
        UUID id = UUID.randomUUID();
        NotificationResponse res = new NotificationResponse(
                id, "farmer1", UUID.randomUUID(), NotificationType.FORECAST_READY, "msg", NotificationStatus.READ, Instant.now()
        );
        when(service.listMyNotifications()).thenReturn(List.of(res));
        when(service.markAsRead(id)).thenReturn(res);

        assertEquals(1, controller.listNotifications().size());
        assertEquals(NotificationStatus.READ, controller.markAsRead(id).status());
    }
}
