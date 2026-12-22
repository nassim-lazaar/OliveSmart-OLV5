package ma.emsi.olivesmart.feature.repository;

import ma.emsi.olivesmart.feature.domain.FeatureSet;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FeatureSetRepository extends JpaRepository<FeatureSet, UUID> {
    Optional<FeatureSet> findTopByParcelIdAndForecastDateOrderByVersionDesc(UUID parcelId, LocalDate forecastDate);
    Optional<FeatureSet> findTopByParcelIdAndCampaignAndForecastDateOrderByVersionDesc(UUID parcelId, int campaign, LocalDate forecastDate);
    List<FeatureSet> findByParcelIdOrderByCreatedAtDesc(UUID parcelId);
}
