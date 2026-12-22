package ma.emsi.olivesmart.farm.repository;

import ma.emsi.olivesmart.farm.domain.Farm;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FarmRepository extends JpaRepository<Farm, UUID> {
    List<Farm> findByOwnerId(String ownerId);
}
