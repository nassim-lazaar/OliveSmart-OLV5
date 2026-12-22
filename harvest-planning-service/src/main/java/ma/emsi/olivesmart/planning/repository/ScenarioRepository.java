package ma.emsi.olivesmart.planning.repository;

import ma.emsi.olivesmart.planning.domain.Scenario;
import ma.emsi.olivesmart.planning.domain.ScenarioType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ScenarioRepository extends JpaRepository<Scenario, UUID> {
    Optional<Scenario> findByCampaignAndType(int campaign, ScenarioType type);
    List<Scenario> findByCampaignOrderByTypeAsc(int campaign);
    List<Scenario> findAllByOrderByCampaignDescTypeAsc();
}
