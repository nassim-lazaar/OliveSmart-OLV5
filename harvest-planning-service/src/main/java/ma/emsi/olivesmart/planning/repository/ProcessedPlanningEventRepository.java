package ma.emsi.olivesmart.planning.repository;

import ma.emsi.olivesmart.planning.domain.ProcessedPlanningEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedPlanningEventRepository extends JpaRepository<ProcessedPlanningEvent, String> {
}
