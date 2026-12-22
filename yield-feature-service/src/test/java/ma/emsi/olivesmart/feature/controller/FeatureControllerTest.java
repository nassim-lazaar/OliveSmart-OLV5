package ma.emsi.olivesmart.feature.controller;

import ma.emsi.olivesmart.feature.dto.FeatureSetRequest;
import ma.emsi.olivesmart.feature.dto.FeatureSetResponse;
import ma.emsi.olivesmart.feature.service.FeatureAssembler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeatureControllerTest {

    @Mock private FeatureAssembler assembler;
    @InjectMocks private FeatureController controller;

    @Test
    void delegatesAllEndpointsToFeatureAssembler() {
        UUID id = UUID.randomUUID();
        UUID parcelId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 8, 15);
        FeatureSetRequest req = new FeatureSetRequest(parcelId, 2026, date);
        FeatureSetResponse res = new FeatureSetResponse(id, parcelId, 2026, date, 1,
                "olv5-morocco-realclimate-sim-v2.0", Instant.now(), Map.of(), List.of());

        when(assembler.assembleFeatureSet(req)).thenReturn(res);
        when(assembler.getLatestFeatureSet(parcelId, date)).thenReturn(res);
        when(assembler.listByParcel(parcelId)).thenReturn(List.of(res));
        when(assembler.getById(id)).thenReturn(res);
        when(assembler.exportCsv()).thenReturn("col\n1\n");

        assertEquals(res, controller.createFeatureSet(req));
        assertEquals(res, controller.getFeatureSets(parcelId, date).getBody());
        assertEquals(List.of(res), controller.getFeatureSets(parcelId, null).getBody());
        assertEquals(res, controller.getById(id));
        assertEquals("col\n1\n", controller.exportDatasetCsv().getBody());
    }
}
