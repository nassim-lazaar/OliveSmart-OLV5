package ma.emsi.olivesmart.harvest.repository;

import ma.emsi.olivesmart.harvest.domain.Harvest;
import ma.emsi.olivesmart.harvest.domain.HarvestStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface HarvestRepository extends JpaRepository<Harvest, UUID> {
    List<Harvest> findByParcelIdOrderByCampaignDescHarvestDateDesc(UUID parcelId);
    List<Harvest> findByStatusOrderByCampaignDesc(HarvestStatus status);
    List<Harvest> findByCampaignOrderByHarvestDateDesc(int campaign);
    List<Harvest> findByStatusAndCampaignOrderByHarvestDateDesc(HarvestStatus status, int campaign);
}
