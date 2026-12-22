package ma.emsi.olivesmart.farm.controller;

import ma.emsi.olivesmart.farm.domain.IrrigationMode;
import ma.emsi.olivesmart.farm.dto.*;
import ma.emsi.olivesmart.farm.service.FarmService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FarmControllerTest {

    @Mock private FarmService farmService;
    @InjectMocks private FarmController controller;

    @Test
    void delegatesAllEndpointsToFarmService() {
        UUID farmId = UUID.randomUUID();
        UUID parcelId = UUID.randomUUID();
        FarmRequest fReq = new FarmRequest("Domaine", "Marrakech-Safi", "farmer1");
        FarmResponse fRes = new FarmResponse(farmId, "Domaine", "Marrakech-Safi", "farmer1");
        ParcelRequest pReq = new ParcelRequest(farmId, "P1", 10.0, null, "Haouzia", 12, IrrigationMode.DRIP, 2500);
        ParcelResponse pRes = new ParcelResponse(parcelId, farmId, "Domaine", "Marrakech-Safi", "farmer1",
                "P1", 10.0, null, 31.6, -7.9, "Haouzia", 12, IrrigationMode.DRIP, 2500, 250.0);

        when(farmService.createFarm(fReq)).thenReturn(fRes);
        when(farmService.listFarms()).thenReturn(List.of(fRes));
        when(farmService.createParcel(pReq)).thenReturn(pRes);
        when(farmService.listParcels()).thenReturn(List.of(pRes));
        when(farmService.getParcelById(parcelId)).thenReturn(pRes);
        when(farmService.getParcelsByFarm(farmId)).thenReturn(List.of(pRes));

        assertEquals(fRes, controller.createFarm(fReq));
        assertEquals(1, controller.listFarms().size());
        assertEquals(pRes, controller.createParcel(pReq));
        assertEquals(1, controller.listParcels().size());
        assertEquals(pRes, controller.getParcel(parcelId));
        assertEquals(1, controller.getParcelsByFarm(farmId).size());
        verify(farmService).getParcelsByFarm(farmId);
    }
}
