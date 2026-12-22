package ma.emsi.olivesmart.forecast.repository;

import ma.emsi.olivesmart.forecast.domain.ForecastRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ForecastRequestRepository extends JpaRepository<ForecastRequest, UUID> {
    List<ForecastRequest> findByParcelIdOrderByCreatedAtDesc(UUID parcelId);
    List<ForecastRequest> findByCampaignOrderByCreatedAtDesc(int campaign);
    List<ForecastRequest> findByParcelIdAndCampaignOrderByCreatedAtDesc(UUID parcelId, int campaign);
    List<ForecastRequest> findAllByOrderByCreatedAtDesc();
}
