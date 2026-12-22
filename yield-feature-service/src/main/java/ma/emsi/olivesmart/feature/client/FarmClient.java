package ma.emsi.olivesmart.feature.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.UUID;

@FeignClient(name = "farm-service", configuration = FeignJwtRelayConfig.class)
public interface FarmClient {

    @GetMapping("/api/parcels/{id}")
    @CircuitBreaker(name = "farmService")
    @Retry(name = "farmService")
    ParcelDto getParcel(@PathVariable("id") UUID id);

    record ParcelDto(
            UUID id,
            UUID farmId,
            String farmName,
            String region,
            String ownerId,
            String name,
            double areaHa,
            double centroidLat,
            double centroidLon,
            String variety,
            int ageYears,
            String irrigationMode,
            int treeCount,
            double treeDensityPerHa
    ) {
    }
}
