package ma.emsi.olivesmart.notification.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import ma.emsi.olivesmart.common.events.*;
import ma.emsi.olivesmart.notification.domain.NotificationType;
import ma.emsi.olivesmart.notification.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AlertEventListenerTest {

    @Mock private NotificationService notificationService;
    private ObjectMapper mapper;
    private AlertEventListener listener;

    @BeforeEach
    void setUp() {
        mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        listener = new AlertEventListener(notificationService, mapper);
    }

    @Test
    void dispatchesAllThreeEventTypesAndIgnoresUnknownKey() throws Exception {
        UUID parcelId = UUID.randomUUID();

        ForecastCompletedEvent fc = new ForecastCompletedEvent(
                "j1", "COMPLETED", UUID.randomUUID(), parcelId, 2026, "s3://u",
                4000.0, 2800.0, 4800.0, 0.9, List.of(), Map.of(),
                "catboost-v2", "olv5-morocco-realclimate-sim-v2.0", 50L, null, "agronomist1", "t", Instant.now()
        );
        listener.onEvent(new Message(mapper.writeValueAsBytes(fc)), OliveEventConstants.RK_FORECAST_COMPLETED);
        verify(notificationService).recordAlertIdempotently(
                eq("j1"), eq(OliveEventConstants.RK_FORECAST_COMPLETED), eq("agronomist1"),
                eq(parcelId), eq(NotificationType.FORECAST_READY), contains("4000")
        );

        PlanGapDetectedEvent gap = new PlanGapDetectedEvent(
                "g1", UUID.randomUUID(), parcelId, 2026, "MEDIAN", 40000.0, 25000.0, -37.5,
                "agronomist1", "t", Instant.now()
        );
        listener.onEvent(new Message(mapper.writeValueAsBytes(gap)), OliveEventConstants.RK_PLAN_GAP_DETECTED);
        verify(notificationService).recordAlertIdempotently(
                eq("g1"), eq(OliveEventConstants.RK_PLAN_GAP_DETECTED), eq("agronomist1"),
                eq(parcelId), eq(NotificationType.PLAN_GAP), contains("-37")
        );

        FeaturesMissingEvent miss = new FeaturesMissingEvent(
                "m1", parcelId, 2026, LocalDate.of(2026, 8, 15), List.of("FARM"),
                "agronomist1", "t", Instant.now()
        );
        listener.onEvent(new Message(mapper.writeValueAsBytes(miss)), OliveEventConstants.RK_FEATURES_MISSING);
        verify(notificationService).recordAlertIdempotently(
                eq("m1"), eq(OliveEventConstants.RK_FEATURES_MISSING), eq("agronomist1"),
                eq(parcelId), eq(NotificationType.MISSING_DATA), contains("FARM")
        );

        listener.onEvent(new Message("{}".getBytes()), "unknown.key");
        verifyNoMoreInteractions(notificationService);
    }
}
