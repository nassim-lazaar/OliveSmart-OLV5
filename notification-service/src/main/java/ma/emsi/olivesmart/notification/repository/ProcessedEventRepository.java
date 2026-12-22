package ma.emsi.olivesmart.notification.repository;

import ma.emsi.olivesmart.notification.domain.ProcessedEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, String> {
}
