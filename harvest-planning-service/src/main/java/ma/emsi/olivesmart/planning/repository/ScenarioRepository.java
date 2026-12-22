package ma.emsi.olivesmart.planning.repository;

import jakarta.persistence.LockModeType;
import ma.emsi.olivesmart.planning.domain.Scenario;
import ma.emsi.olivesmart.planning.domain.ScenarioType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ScenarioRepository extends JpaRepository<Scenario, UUID> {
    Optional<Scenario> findByCampaignAndType(int campaign, ScenarioType type);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Scenario s WHERE s.campaign = :campaign AND s.type = :type")
    Optional<Scenario> findByCampaignAndTypeForUpdate(@Param("campaign") int campaign, @Param("type") ScenarioType type);

    @Modifying
    @Query(value = "INSERT INTO scenarios (id, campaign, type, total_kg, labor_needs, logistics) " +
            "VALUES (:id, :campaign, :type, 0.0, 0, '') " +
            "ON CONFLICT (campaign, type) DO NOTHING", nativeQuery = true)
    void insertIfAbsent(@Param("id") UUID id, @Param("campaign") int campaign, @Param("type") String type);

    List<Scenario> findByCampaignOrderByTypeAsc(int campaign);
    List<Scenario> findAllByOrderByCampaignDescTypeAsc();
}
