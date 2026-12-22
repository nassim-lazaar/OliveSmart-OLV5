package ma.emsi.olivesmart.notification.repository;

import ma.emsi.olivesmart.notification.domain.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {
    List<Notification> findByUserIdOrderByCreatedAtDesc(String userId);
    List<Notification> findAllByOrderByCreatedAtDesc();
}
