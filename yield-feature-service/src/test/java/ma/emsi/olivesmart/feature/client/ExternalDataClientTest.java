package ma.emsi.olivesmart.feature.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.emsi.olivesmart.feature.domain.DataProvenance;
import ma.emsi.olivesmart.feature.domain.ExternalDataCacheEntry;
import ma.emsi.olivesmart.feature.repository.ExternalDataCacheRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExternalDataClientTest {

    @Mock
    private ExternalDataCacheRepository cacheRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AtomicInteger httpCalls;

    @BeforeEach
    void setUp() {
        httpCalls = new AtomicInteger(0);
    }

    private ExternalDataClient buildClient(ExchangeFunction exchangeFunction) {
        WebClient.Builder builder = WebClient.builder().exchangeFunction(exchangeFunction);
        return new ExternalDataClient(
                builder, cacheRepository, objectMapper,
                "https://mock.nasa/power", "http://mock.ml:8090", 7, 8, 6, 10
        );
    }

    @Test
    void returnsLiveNasaPowerAndRespectsAntiLeakageCutoff() {
        when(cacheRepository.findById(anyString())).thenReturn(Optional.empty());
        when(cacheRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        String json = """
                {
                  "properties": {
                    "parameter": {
                      "T2M": {"202606": 22.0, "202607": 26.0, "202609": 99.0, "202613": 19.0},
                      "PRECTOTCORR": {"202606": 1.0, "202607": 0.5, "202609": 50.0},
                      "ALLSKY_SFC_SW_DWN": {"202606": 24.0, "202607": 25.0},
                      "RH2M": {"202606": 45.0, "202607": 40.0}
                    }
                  }
                }
                """;
        ExternalDataClient client = buildClient(req -> {
            httpCalls.incrementAndGet();
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .body(json)
                    .build());
        });

        ExternalDataClient.SourceResult res = client.fetchNasaPowerClimateWithProvenance(
                31.45, -7.95, 2026, LocalDate.of(2026, 8, 15));

        assertEquals(DataProvenance.LIVE, res.provenance());
        assertNull(res.reason());
        // Must exclude 202609 (>= cutoff 202608) and 202613 (annual summary)
        assertEquals(24.0, res.values().get("temp_mean_c"));
        assertEquals(45.6, res.values().get("precip_cum_mm"));
        assertEquals(1, httpCalls.get());
    }

    @Test
    void returnsFallbackWhenNasaPowerFailsAndReadsFromCacheWhenValid() throws Exception {
        when(cacheRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(cacheRepository.findById(anyString())).thenReturn(Optional.empty());

        ExternalDataClient failingClient = buildClient(req -> {
            httpCalls.incrementAndGet();
            return Mono.error(new RuntimeException("network down"));
        });
        ExternalDataClient.SourceResult fb = failingClient.fetchNasaPowerClimateWithProvenance(
                31.45, -7.95, 2026, LocalDate.of(2026, 8, 15));
        assertEquals(DataProvenance.FALLBACK, fb.provenance());
        assertTrue(fb.reason().contains("nasa_power_error"));
        assertEquals(1, httpCalls.get());

        ExternalDataCacheEntry cachedEntry = new ExternalDataCacheEntry(
                "k", "NASA_POWER", DataProvenance.LIVE,
                objectMapper.writeValueAsString(fb.values()), null,
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600)
        );
        when(cacheRepository.findById(anyString())).thenReturn(Optional.of(cachedEntry));

        ExternalDataClient.SourceResult fromCache = failingClient.fetchNasaPowerClimateWithProvenance(
                31.45, -7.95, 2026, LocalDate.of(2026, 8, 15));
        assertEquals(DataProvenance.LIVE, fromCache.provenance());
        assertEquals(1, httpCalls.get()); // No second HTTP call!
    }

    @Test
    void parsesLiveEarthObsAndHandlesPartialFallback() {
        when(cacheRepository.findById(anyString())).thenReturn(Optional.empty());
        when(cacheRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        String eoJson = """
                {
                  "sentinel2": {
                    "provenance": "LIVE",
                    "scene_id": "S2B_29RNQ_20260709_0_L2A",
                    "ndvi_mean": 0.34,
                    "ndvi_peak": 0.61,
                    "ndmi_mean": -0.03
                  },
                  "wapor": {
                    "provenance": "FALLBACK",
                    "reason": "L1-AETI-D_nodata_or_outside_extent"
                  }
                }
                """;
        ExternalDataClient client = buildClient(req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body(eoJson)
                .build()));

        ExternalDataClient.EarthObsResult eo = client.fetchEarthObservations(
                31.45, -7.95, 22.0, 200.0, "DRIP", LocalDate.of(2026, 8, 15));

        assertEquals(DataProvenance.LIVE, eo.sentinel2().provenance());
        assertEquals(0.34, eo.sentinel2().values().get("ndvi_mean"));
        assertEquals(-0.03, eo.sentinel2().values().get("ndwi_mean"));
        assertEquals(DataProvenance.FALLBACK, eo.wapor().provenance());
        assertEquals("L1-AETI-D_nodata_or_outside_extent", eo.wapor().reason());
    }
}
