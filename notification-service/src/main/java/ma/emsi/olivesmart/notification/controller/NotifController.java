package ma.emsi.olivesmart.notification.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import ma.emsi.olivesmart.notification.dto.NotificationResponse;
import ma.emsi.olivesmart.notification.service.NotificationService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
@Tag(name = "Notifications", description = "Alertes agronomiques (prévision prête, écart important, données manquantes) et accusés de lecture")
public class NotifController {

    private final NotificationService notificationService;

    public NotifController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    @Operation(summary = "Lister les notifications de l'utilisateur courant")
    public List<NotificationResponse> listNotifications() {
        return notificationService.listMyNotifications();
    }

    @PutMapping("/{id}/read")
    @Operation(summary = "Marquer une notification comme lue (accusé de réception)")
    public NotificationResponse markAsRead(@PathVariable("id") UUID id) {
        return notificationService.markAsRead(id);
    }
}
