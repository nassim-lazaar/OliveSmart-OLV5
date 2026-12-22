package ma.emsi.olivesmart.forecast.repository;

import ma.emsi.olivesmart.forecast.domain.ProcessedForecastEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedForecastEventRepository extends JpaRepository<ProcessedForecastEvent, String> {
}
