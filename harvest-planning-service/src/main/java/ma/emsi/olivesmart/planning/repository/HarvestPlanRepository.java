package ma.emsi.olivesmart.planning.repository;

import ma.emsi.olivesmart.planning.domain.HarvestPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface HarvestPlanRepository extends JpaRepository<HarvestPlan, UUID> {
    List<HarvestPlan> findByCampaignAndParcelId(int campaign, UUID parcelId);
    List<HarvestPlan> findByCampaign(int campaign);
}
