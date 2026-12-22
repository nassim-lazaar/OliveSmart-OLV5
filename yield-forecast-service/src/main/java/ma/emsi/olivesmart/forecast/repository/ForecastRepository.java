package ma.emsi.olivesmart.forecast.repository;

import ma.emsi.olivesmart.forecast.domain.Forecast;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ForecastRepository extends JpaRepository<Forecast, UUID> {
    Optional<Forecast> findByRequestId(UUID requestId);
}
