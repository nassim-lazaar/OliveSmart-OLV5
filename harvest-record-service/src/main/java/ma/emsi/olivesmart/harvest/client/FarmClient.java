package ma.emsi.olivesmart.harvest.client;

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
    FarmParcelDto getParcel(@PathVariable("id") UUID id);
}
