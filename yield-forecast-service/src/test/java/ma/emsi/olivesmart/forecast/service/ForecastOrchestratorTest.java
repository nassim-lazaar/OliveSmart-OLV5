package ma.emsi.olivesmart.forecast.service;

import ma.emsi.olivesmart.common.events.ForecastCompletedEvent;
import ma.emsi.olivesmart.common.events.ForecastRequestedEvent;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.forecast.client.FeatureClient;
import ma.emsi.olivesmart.forecast.domain.Forecast;
import ma.emsi.olivesmart.forecast.domain.ForecastRequest;
import ma.emsi.olivesmart.forecast.domain.ProcessedForecastEvent;
import ma.emsi.olivesmart.forecast.domain.RequestStatus;
import ma.emsi.olivesmart.forecast.dto.ForecastRequestDto;
import ma.emsi.olivesmart.forecast.dto.ForecastResponse;
import ma.emsi.olivesmart.forecast.dto.ForecastStatusDto;
import ma.emsi.olivesmart.forecast.messaging.ForecastMessaging;
import ma.emsi.olivesmart.forecast.repository.ForecastRepository;
import ma.emsi.olivesmart.forecast.repository.ForecastRequestRepository;
import ma.emsi.olivesmart.forecast.repository.ProcessedForecastEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ForecastOrchestratorTest {

    @Mock private ForecastRequestRepository requestRepository;
    @Mock private ForecastRepository forecastRepository;
    @Mock private ProcessedForecastEventRepository processedEventRepository;
    @Mock private FeatureClient featureClient;
    @Mock private ForecastMessaging messaging;
    @Mock private ParcelGuard parcelGuard;

    private ForecastOrchestrator orchestrator;
    private UUID parcelId;

    @BeforeEach
    void setUp() {
        orchestrator = new ForecastOrchestrator(
                requestRepository, forecastRepository, processedEventRepository,
                featureClient, messaging, parcelGuard, "catboost-v2", "No guarantee"
        );
        parcelId = UUID.randomUUID();
    }

    @Test
    void submitsForecastAndPublishesRequestedEvent() {
        UUID fsId = UUID.randomUUID();
        when(featureClient.assembleFeatureSet(any())).thenReturn(new FeatureClient.FeatureSetDto(
                fsId, parcelId, 2026, LocalDate.of(2026, 8, 15), 1,
                "olv5-morocco-realclimate-sim-v2.0", Map.of("area_ha", 12.5)
        ));
        when(parcelGuard.getCurrentUsername()).thenReturn("agronomist1");
        when(requestRepository.save(any(ForecastRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        ForecastStatusDto dto = orchestrator.submitForecast(
                new ForecastRequestDto(parcelId, 2026, LocalDate.of(2026, 8, 15), null)
        );
        assertEquals(RequestStatus.PENDING, dto.status());
        assertEquals("catboost-v2", dto.modelVersion());
        verify(messaging).publishForecastRequested(any(ForecastRequestedEvent.class));
    }

    @Test
    void handlesForecastCompletedAndFailedAndSkipsDuplicates() {
        UUID reqId = UUID.randomUUID();
        ForecastRequest req = new ForecastRequest(reqId, parcelId, 2026, LocalDate.of(2026, 8, 15),
                UUID.randomUUID(), "olv5-morocco-realclimate-sim-v2.0", "catboost-v2", "agronomist1");

        ForecastCompletedEvent okEvent = new ForecastCompletedEvent(
                "fcst-" + reqId, "COMPLETED", reqId, parcelId, 2026, "s3://uri",
                4100.0, 2800.0, 4800.0, 0.90,
                List.of(new ForecastCompletedEvent.ExplanationItem("irrigation_encoded", 900.0)),
                Map.of(), "catboost-v2", "olv5-morocco-realclimate-sim-v2.0", 120L,
                null, "agronomist1", "trace-1", Instant.now()
        );

        when(processedEventRepository.existsById("forecast.completed:" + okEvent.jobId())).thenReturn(true);
        orchestrator.handleForecastCompleted(okEvent);
        verify(forecastRepository, never()).save(any());

        when(processedEventRepository.existsById("forecast.completed:" + okEvent.jobId())).thenReturn(false);
        when(requestRepository.findById(reqId)).thenReturn(Optional.of(req));
        orchestrator.handleForecastCompleted(okEvent);
        assertEquals(RequestStatus.COMPLETED, req.getStatus());
        verify(processedEventRepository).save(any(ProcessedForecastEvent.class));
        verify(forecastRepository).save(any(Forecast.class));

        ForecastCompletedEvent failEvent = new ForecastCompletedEvent(
                "fcst-fail", "FAILED", reqId, parcelId, 2026, null,
                null, null, null, null, List.of(), Map.of(),
                "catboost-v2", "olv5-morocco-realclimate-sim-v2.0", 0L, "ERR_WORKER",
                "agronomist1", "t", Instant.now()
        );
        when(processedEventRepository.existsById("forecast.completed:fcst-fail")).thenReturn(false);
        orchestrator.handleForecastCompleted(failEvent);
        assertEquals(RequestStatus.FAILED, req.getStatus());
        assertEquals("ERR_WORKER", req.getErrorCode());
    }

    @Test
    void getsAndListsForecastsWithFilters() {
        UUID reqId = UUID.randomUUID();
        ForecastRequest req = new ForecastRequest(reqId, parcelId, 2026, LocalDate.of(2026, 8, 15),
                UUID.randomUUID(), "olv5-morocco-realclimate-sim-v2.0", "catboost-v2", "agronomist1");
        Forecast f = new Forecast(UUID.randomUUID(), req, 4100.0, 2800.0, 4800.0, 0.9, "s3://u", 100L, "disc");
        f.addExplanation("area_ha", 120.0);

        when(requestRepository.findById(reqId)).thenReturn(Optional.of(req));
        when(forecastRepository.findByRequestId(reqId)).thenReturn(Optional.of(f));
        ForecastResponse single = orchestrator.getForecast(reqId);
        assertEquals(4100.0, single.estimateKgHa());
        assertEquals(1, single.explanations().size());

        when(parcelGuard.canAccessParcel(parcelId)).thenReturn(true);
        when(requestRepository.findByParcelIdAndCampaignOrderByCreatedAtDesc(parcelId, 2026)).thenReturn(List.of(req));
        when(requestRepository.findByParcelIdOrderByCreatedAtDesc(parcelId)).thenReturn(List.of(req));
        when(requestRepository.findByCampaignOrderByCreatedAtDesc(2026)).thenReturn(List.of(req));
        when(requestRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(req));

        assertEquals(1, orchestrator.listForecasts(parcelId, 2026).size());
        assertEquals(1, orchestrator.listForecasts(parcelId, null).size());
        assertEquals(1, orchestrator.listForecasts(null, 2026).size());
        assertEquals(1, orchestrator.listForecasts(null, null).size());
        assertThrows(ResourceNotFoundException.class, () -> orchestrator.getForecast(UUID.randomUUID()));
    }
}
