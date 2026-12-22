package ma.emsi.olivesmart.farm.service;

import ma.emsi.olivesmart.common.exception.AccessDeniedParcelException;
import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.OliveRoles;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.farm.domain.Farm;
import ma.emsi.olivesmart.farm.domain.IrrigationMode;
import ma.emsi.olivesmart.farm.domain.Parcel;
import ma.emsi.olivesmart.farm.dto.*;
import ma.emsi.olivesmart.farm.mapper.FarmGeoMapper;
import ma.emsi.olivesmart.farm.repository.FarmRepository;
import ma.emsi.olivesmart.farm.repository.ParcelRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FarmServiceTest {

    @Mock private FarmRepository farmRepository;
    @Mock private ParcelRepository parcelRepository;
    @Mock private ParcelGuard parcelGuard;

    private FarmService service;
    private GeoJsonPolygonDto polygonDto;

    @BeforeEach
    void setUp() {
        service = new FarmService(farmRepository, parcelRepository, new FarmGeoMapper(), parcelGuard);
        polygonDto = new GeoJsonPolygonDto("Polygon", List.of(List.of(
                List.of(-7.9, 31.6), List.of(-7.8, 31.6), List.of(-7.8, 31.7), List.of(-7.9, 31.7), List.of(-7.9, 31.6)
        )));
    }

    @Test
    void createsFarmWithDefaultOrExplicitOwner() {
        when(farmRepository.save(any(Farm.class))).thenAnswer(inv -> inv.getArgument(0));
        when(parcelGuard.getCurrentUsername()).thenReturn("farmer1");

        FarmResponse r1 = service.createFarm(new FarmRequest("Domaine A", "Marrakech-Safi", null));
        assertEquals("farmer1", r1.ownerId());

        FarmResponse r2 = service.createFarm(new FarmRequest("Domaine B", "Fes-Meknes", "owner2"));
        assertEquals("owner2", r2.ownerId());
    }

    @Test
    void listsFarmsFilteredByRole() {
        Farm f1 = new Farm(UUID.randomUUID(), "F1", "Marrakech-Safi", "farmer1");
        when(parcelGuard.hasRole(OliveRoles.ADMIN)).thenReturn(true);
        when(farmRepository.findAll()).thenReturn(List.of(f1));
        assertEquals(1, service.listFarms().size());

        when(parcelGuard.hasRole(OliveRoles.ADMIN)).thenReturn(false);
        when(parcelGuard.hasRole(OliveRoles.AGRONOMIST)).thenReturn(false);
        when(parcelGuard.hasRole(OliveRoles.DATA_SCIENTIST)).thenReturn(false);
        when(parcelGuard.getCurrentUsername()).thenReturn("farmer1");
        when(farmRepository.findByOwnerId("farmer1")).thenReturn(List.of(f1));
        assertEquals(1, service.listFarms().size());
    }

    @Test
    void createParcelEnforcesOwnershipAreaAndDensityRules() {
        UUID farmId = UUID.randomUUID();
        Farm farm = new Farm(farmId, "Domaine", "Marrakech-Safi", "ownerA");
        when(farmRepository.findById(farmId)).thenReturn(Optional.of(farm));
        when(parcelGuard.isPrivileged()).thenReturn(false);
        when(parcelGuard.getCurrentUsername()).thenReturn("otherFarmer");

        assertThrows(AccessDeniedParcelException.class, () -> service.createParcel(
                new ParcelRequest(farmId, "P1", 10.0, polygonDto, "Haouzia", 10, IrrigationMode.DRIP, 2500)));

        when(parcelGuard.isPrivileged()).thenReturn(true);
        assertThrows(BusinessRuleException.class, () -> service.createParcel(
                new ParcelRequest(farmId, "P1", 0.0, polygonDto, "Haouzia", 10, IrrigationMode.DRIP, 2500)));
        assertThrows(BusinessRuleException.class, () -> service.createParcel(
                new ParcelRequest(farmId, "P1", 10.0, polygonDto, "Haouzia", 10, IrrigationMode.DRIP, 50)));

        when(parcelRepository.save(any(Parcel.class))).thenAnswer(inv -> inv.getArgument(0));
        ParcelResponse saved = service.createParcel(
                new ParcelRequest(farmId, "P1", 10.0, polygonDto, "Haouzia", 10, IrrigationMode.DRIP, 2500));
        assertEquals(250.0, saved.treeDensityPerHa());
    }

    @Test
    void getsAndFiltersParcelsAndHandlesMissingFarmOrParcel() {
        UUID farmId = UUID.randomUUID();
        UUID parcelId = UUID.randomUUID();
        Farm farm = new Farm(farmId, "Domaine", "Marrakech-Safi", "farmer1");
        Parcel p = new Parcel(parcelId, farm, "P1", 10.0, null, "Haouzia", 10, IrrigationMode.DRIP, 2500);

        when(parcelRepository.findByIdWithFarm(parcelId)).thenReturn(Optional.of(p));
        assertEquals("P1", service.getParcelById(parcelId).name());
        verify(parcelGuard).assertCanAccessParcel(parcelId, "farmer1");

        when(farmRepository.existsById(farmId)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class, () -> service.getParcelsByFarm(farmId));

        when(farmRepository.existsById(farmId)).thenReturn(true);
        when(parcelRepository.findByFarmIdWithFarm(farmId)).thenReturn(List.of(p));
        when(parcelGuard.canAccessParcel(parcelId, "farmer1")).thenReturn(true);
        assertEquals(1, service.getParcelsByFarm(farmId).size());

        when(parcelRepository.findAllWithFarm()).thenReturn(List.of(p));
        assertEquals(1, service.listParcels().size());
    }
}
