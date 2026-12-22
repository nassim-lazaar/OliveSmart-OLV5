package ma.emsi.olivesmart.forecast.controller;

import ma.emsi.olivesmart.forecast.domain.RequestStatus;
import ma.emsi.olivesmart.forecast.dto.ForecastRequestDto;
import ma.emsi.olivesmart.forecast.dto.ForecastResponse;
import ma.emsi.olivesmart.forecast.dto.ForecastStatusDto;
import ma.emsi.olivesmart.forecast.service.ForecastOrchestrator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ForecastControllerTest {

    @Mock private ForecastOrchestrator orchestrator;
    @InjectMocks private ForecastController controller;

    @Test
    void delegatesAllEndpointsToOrchestrator() {
        UUID reqId = UUID.randomUUID();
        UUID parcelId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 8, 15);
        ForecastRequestDto dto = new ForecastRequestDto(parcelId, 2026, date, "catboost-v2");
        ForecastStatusDto status = new ForecastStatusDto(reqId, "fcst-1", parcelId, 2026, date,
                UUID.randomUUID(), "olv5-morocco-realclimate-sim-v2.0", "catboost-v2", RequestStatus.PENDING, Instant.now());
        ForecastResponse res = new ForecastResponse(reqId, null, parcelId, 2026, date, UUID.randomUUID(),
                "olv5-morocco-realclimate-sim-v2.0", "catboost-v2", RequestStatus.COMPLETED,
                4000.0, 2800.0, 4800.0, 0.9, "s3://u", 100L, "disc", null, Instant.now(), List.of());

        when(orchestrator.submitForecast(dto)).thenReturn(status);
        when(orchestrator.getForecast(reqId)).thenReturn(res);
        when(orchestrator.listForecasts(parcelId, 2026)).thenReturn(List.of(res));

        assertEquals(status, controller.requestForecast(dto));
        assertEquals(res, controller.getForecast(reqId));
        assertEquals(1, controller.listForecasts(parcelId, 2026).size());
    }
}
