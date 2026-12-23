package ma.emsi.olivesmart.feature.repository;

import ma.emsi.olivesmart.feature.domain.ExternalDataCacheEntry;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExternalDataCacheRepository extends JpaRepository<ExternalDataCacheEntry, String> {
}
