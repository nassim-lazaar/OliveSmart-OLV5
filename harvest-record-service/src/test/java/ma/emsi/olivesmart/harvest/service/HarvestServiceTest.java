package ma.emsi.olivesmart.harvest.service;

import ma.emsi.olivesmart.common.events.HarvestValidatedEvent;
import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.harvest.client.FarmClient;
import ma.emsi.olivesmart.harvest.client.FarmParcelDto;
import ma.emsi.olivesmart.harvest.domain.Harvest;
import ma.emsi.olivesmart.harvest.domain.HarvestStatus;
import ma.emsi.olivesmart.harvest.dto.HarvestRequest;
import ma.emsi.olivesmart.harvest.dto.HarvestResponse;
import ma.emsi.olivesmart.harvest.messaging.HarvestPublisher;
import ma.emsi.olivesmart.harvest.repository.HarvestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class HarvestServiceTest {

    @Mock
    private HarvestRepository harvestRepository;
    @Mock
    private FarmClient farmClient;
    @Mock
    private HarvestPublisher harvestPublisher;
    @Mock
    private ParcelGuard parcelGuard;

    private HarvestService service;
    private UUID parcelId;

    @BeforeEach
    void setUp() {
        service = new HarvestService(harvestRepository, farmClient, harvestPublisher, parcelGuard, 100.0, 25000.0);
        parcelId = UUID.randomUUID();
    }

    @Test
    void shouldRejectAberrantYieldAbovePlausibleBound() {
        FarmParcelDto parcel = new FarmParcelDto(parcelId, UUID.randomUUID(), "Domaine Test",
                "Marrakech-Safi", "farmer1", "P1", 10.0, "Haouzia", 15, "DRIP", 2500);
        when(farmClient.getParcel(parcelId)).thenReturn(parcel);

        HarvestRequest aberrant = new HarvestRequest(parcelId, 2026, LocalDate.of(2026, 11, 15), 500_000.0);

        BusinessRuleException ex = assertThrows(BusinessRuleException.class, () -> service.declareHarvest(aberrant));
        assertTrue(ex.getMessage().contains("aberrant"));
        verify(harvestRepository, never()).save(any());
    }

    @Test
    void shouldDeclareAndValidateHarvestAndPublishEvent() {
        FarmParcelDto parcel = new FarmParcelDto(parcelId, UUID.randomUUID(), "Domaine Test",
                "Marrakech-Safi", "farmer1", "P1", 10.0, "Haouzia", 15, "DRIP", 2500);
        when(farmClient.getParcel(parcelId)).thenReturn(parcel);
        when(parcelGuard.getCurrentUsername()).thenReturn("farmer1");
        when(harvestRepository.save(any(Harvest.class))).thenAnswer(inv -> inv.getArgument(0));

        HarvestResponse declared = service.declareHarvest(
                new HarvestRequest(parcelId, 2026, LocalDate.of(2026, 11, 15), 40_000.0)
        );
        assertEquals(4000.0, declared.yieldKgHa());
        assertEquals(HarvestStatus.DECLARED, declared.status());

        Harvest entity = new Harvest(declared.id(), parcelId, 2026, LocalDate.of(2026, 11, 15),
                40_000.0, 10.0, 4000.0, HarvestStatus.DECLARED, "farmer1", null);
        when(harvestRepository.findById(declared.id())).thenReturn(Optional.of(entity));
        when(parcelGuard.getCurrentUsername()).thenReturn("agronomist1");

        HarvestResponse validated = service.validateHarvest(declared.id());
        assertEquals(HarvestStatus.VALIDATED, validated.status());
        assertNotNull(validated.validatedAt());
        verify(harvestPublisher, times(1)).publishValidated(any(HarvestValidatedEvent.class));
    }
}
