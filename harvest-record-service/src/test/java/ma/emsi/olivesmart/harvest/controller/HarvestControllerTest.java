package ma.emsi.olivesmart.harvest.controller;

import ma.emsi.olivesmart.harvest.domain.HarvestStatus;
import ma.emsi.olivesmart.harvest.dto.HarvestRequest;
import ma.emsi.olivesmart.harvest.dto.HarvestResponse;
import ma.emsi.olivesmart.harvest.service.HarvestService;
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
class HarvestControllerTest {

    @Mock private HarvestService service;
    @InjectMocks private HarvestController controller;

    @Test
    void delegatesAllEndpointsToHarvestService() {
        UUID id = UUID.randomUUID();
        UUID parcelId = UUID.randomUUID();
        HarvestRequest req = new HarvestRequest(parcelId, 2026, LocalDate.of(2026, 11, 15), 30000.0);
        HarvestResponse res = new HarvestResponse(id, parcelId, 2026, LocalDate.of(2026, 11, 15),
                30000.0, 10.0, 3000.0, HarvestStatus.DECLARED, "farmer1", null, null);
        HarvestResponse val = new HarvestResponse(id, parcelId, 2026, LocalDate.of(2026, 11, 15),
                30000.0, 10.0, 3000.0, HarvestStatus.VALIDATED, "farmer1", Instant.now(), null);
        HarvestResponse rej = new HarvestResponse(id, parcelId, 2026, LocalDate.of(2026, 11, 15),
                30000.0, 10.0, 3000.0, HarvestStatus.REJECTED, "farmer1", null, "bad");

        when(service.declareHarvest(req)).thenReturn(res);
        when(service.listHarvests(HarvestStatus.DECLARED, 2026)).thenReturn(List.of(res));
        when(service.getHarvestsByParcel(parcelId)).thenReturn(List.of(res));
        when(service.validateHarvest(id)).thenReturn(val);
        when(service.rejectHarvest(id, "bad")).thenReturn(rej);

        assertEquals(res, controller.declareHarvest(req));
        assertEquals(1, controller.listHarvests(HarvestStatus.DECLARED, 2026).size());
        assertEquals(1, controller.getHarvestsByParcel(parcelId).size());
        assertEquals(HarvestStatus.VALIDATED, controller.validateHarvest(id).status());
        assertEquals(HarvestStatus.REJECTED, controller.rejectHarvest(id, "bad").status());
    }
}
