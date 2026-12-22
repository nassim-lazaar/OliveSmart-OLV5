package ma.emsi.olivesmart.feature.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@FeignClient(name = "harvest-record-service", configuration = FeignJwtRelayConfig.class)
public interface HarvestClient {

    @GetMapping("/api/parcels/{id}/harvests")
    @CircuitBreaker(name = "harvestRecordService")
    @Retry(name = "harvestRecordService")
    List<HarvestDto> getHarvestsByParcel(@PathVariable("id") UUID parcelId);

    record HarvestDto(
            UUID id,
            UUID parcelId,
            int campaign,
            LocalDate harvestDate,
            double quantityKg,
            double areaHa,
            double yieldKgHa,
            String status
    ) {
    }
}
