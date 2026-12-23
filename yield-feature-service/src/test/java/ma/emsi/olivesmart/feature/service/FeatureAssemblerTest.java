package ma.emsi.olivesmart.feature.service;

import ma.emsi.olivesmart.common.events.FeaturesMissingEvent;
import ma.emsi.olivesmart.common.events.FeaturesReadyEvent;
import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.feature.client.ExternalDataClient;
import ma.emsi.olivesmart.feature.client.FarmClient;
import ma.emsi.olivesmart.feature.client.HarvestClient;
import ma.emsi.olivesmart.feature.domain.DataProvenance;
import ma.emsi.olivesmart.feature.domain.FeatureSet;
import ma.emsi.olivesmart.feature.dto.FeatureSetRequest;
import ma.emsi.olivesmart.feature.dto.FeatureSetResponse;
import ma.emsi.olivesmart.feature.messaging.FeaturePublisher;
import ma.emsi.olivesmart.feature.repository.FeatureSetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FeatureAssemblerTest {

    @Mock private FeatureSetRepository featureSetRepository;
    @Mock private FarmClient farmClient;
    @Mock private HarvestClient harvestClient;
    @Mock private ExternalDataClient externalDataClient;
    @Mock private FeaturePublisher featurePublisher;
    @Mock private ParcelGuard parcelGuard;

    private FeatureAssembler assembler;
    private UUID parcelId;

    @BeforeEach
    void setUp() {
        assembler = new FeatureAssembler(
                featureSetRepository, farmClient, harvestClient, externalDataClient,
                featurePublisher, parcelGuard, "olv5-morocco-realclimate-sim-v2.0"
        );
        parcelId = UUID.randomUUID();
    }

    @Test
    void shouldRejectForecastDateAfterCampaignHarvestToPreventTemporalLeakage() {
        FeatureSetRequest leakyRequest = new FeatureSetRequest(parcelId, 2026, LocalDate.of(2026, 12, 10));
        BusinessRuleException ex = assertThrows(BusinessRuleException.class, () -> assembler.assembleFeatureSet(leakyRequest));
        assertTrue(ex.getMessage().toLowerCase().contains("leakage"));
        verifyNoInteractions(farmClient, externalDataClient);
    }

    @Test
    void shouldAssembleVersionedFeatureSetUsingOnlyPastValidatedHarvests() {
        FarmClient.ParcelDto parcel = new FarmClient.ParcelDto(
                parcelId, UUID.randomUUID(), "Domaine", "Marrakech-Safi", "farmer1", "P1",
                12.5, 31.6, -7.9, "Haouzia", 18, "DRIP", 3000, 240.0
        );
        HarvestClient.HarvestDto oldValid = new HarvestClient.HarvestDto(
                UUID.randomUUID(), parcelId, 2025, LocalDate.of(2025, 11, 15), 37500.0, 12.5, 3000.0, "VALIDATED");
        HarvestClient.HarvestDto olderValid = new HarvestClient.HarvestDto(
                UUID.randomUUID(), parcelId, 2024, LocalDate.of(2024, 11, 15), 25000.0, 12.5, 2000.0, "VALIDATED");
        HarvestClient.HarvestDto futureLeak = new HarvestClient.HarvestDto(
                UUID.randomUUID(), parcelId, 2026, LocalDate.of(2026, 11, 15), 124987.5, 12.5, 9999.0, "VALIDATED");
        HarvestClient.HarvestDto unvalidated = new HarvestClient.HarvestDto(
                UUID.randomUUID(), parcelId, 2023, LocalDate.of(2023, 11, 15), 124987.5, 12.5, 9999.0, "DECLARED");

        when(farmClient.getParcel(parcelId)).thenReturn(parcel);
        when(harvestClient.getHarvestsByParcel(parcelId)).thenReturn(List.of(oldValid, olderValid, futureLeak, unvalidated));
        when(externalDataClient.fetchNasaPowerClimateWithProvenance(anyDouble(), anyDouble(), anyInt(), any()))
                .thenReturn(new ExternalDataClient.SourceResult(
                        Map.of("temp_mean_c", 20.0, "precip_cum_mm", 320.0, "rh_mean_pct", 60.0),
                        DataProvenance.LIVE, null));
        when(externalDataClient.fetchEarthObservations(anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyString(), any()))
                .thenReturn(new ExternalDataClient.EarthObsResult(
                        new ExternalDataClient.SourceResult(Map.of("ndvi_mean", 0.55), DataProvenance.LIVE, null),
                        new ExternalDataClient.SourceResult(Map.of("eta_mm", 380.0), DataProvenance.FALLBACK, "timeout")
                ));
        when(featureSetRepository.findTopByParcelIdAndCampaignAndForecastDateOrderByVersionDesc(any(), anyInt(), any()))
                .thenReturn(Optional.empty());
        when(featureSetRepository.save(any(FeatureSet.class))).thenAnswer(inv -> inv.getArgument(0));

        FeatureSetResponse res = assembler.assembleFeatureSet(new FeatureSetRequest(parcelId, 2026, LocalDate.of(2026, 8, 15)));
        assertEquals("olv5-morocco-realclimate-sim-v2.0", res.datasetVersion());
        assertEquals(1, res.version());
        assertEquals(3000.0, res.featureVector().get("prev_yield_kg_ha"));
        assertEquals(2500.0, res.featureVector().get("avg_hist_yield_kg_ha"));
        assertEquals(3.0, res.featureVector().get("irrigation_encoded"));
        assertEquals(2.0, res.featureVector().get("variety_encoded"));
        assertEquals(DataProvenance.LIVE, res.sourceProvenance().get("NASA_POWER"));
        assertEquals(DataProvenance.LIVE, res.sourceProvenance().get("SENTINEL2"));
        assertEquals(DataProvenance.FALLBACK, res.sourceProvenance().get("WAPOR"));
        assertEquals(12.5, res.areaHa());
        assertEquals("Marrakech-Safi", res.region());
        verify(featurePublisher).publishFeaturesReady(any(FeaturesReadyEvent.class));
    }

    @Test
    void shouldPublishMissingEventWhenFarmDataInvalid() {
        FarmClient.ParcelDto badParcel = new FarmClient.ParcelDto(
                parcelId, UUID.randomUUID(), "Domaine", "Marrakech-Safi", "farmer1", "P1",
                0.0, 31.6, -7.9, "Picholine", 18, "MIXED", 0, 0.0
        );
        when(farmClient.getParcel(parcelId)).thenReturn(badParcel);
        when(harvestClient.getHarvestsByParcel(parcelId)).thenThrow(new RuntimeException("down"));
        when(externalDataClient.fetchNasaPowerClimateWithProvenance(anyDouble(), anyDouble(), anyInt(), any()))
                .thenReturn(new ExternalDataClient.SourceResult(Map.of(), DataProvenance.FALLBACK, "down"));
        when(externalDataClient.fetchEarthObservations(anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyString(), any()))
                .thenReturn(new ExternalDataClient.EarthObsResult(
                        new ExternalDataClient.SourceResult(Map.of(), DataProvenance.FALLBACK, "down"),
                        new ExternalDataClient.SourceResult(Map.of(), DataProvenance.FALLBACK, "down")
                ));
        when(parcelGuard.getCurrentUsername()).thenReturn("agronomist1");

        assertThrows(BusinessRuleException.class, () ->
                assembler.assembleFeatureSet(new FeatureSetRequest(parcelId, 2026, LocalDate.of(2026, 8, 15))));
        verify(featurePublisher).publishFeaturesMissing(any(FeaturesMissingEvent.class));
    }

    @Test
    void shouldGetListAndExportCsv() {
        FeatureSet fs = new FeatureSet(UUID.randomUUID(), parcelId, 2026, LocalDate.of(2026, 8, 15), 1, "olv5-morocco-realclimate-sim-v2.0");
        fs.addValue("area_ha", 12.5, ma.emsi.olivesmart.feature.domain.DataSource.FARM);

        when(featureSetRepository.findTopByParcelIdAndForecastDateOrderByVersionDesc(parcelId, LocalDate.of(2026, 8, 15)))
                .thenReturn(Optional.of(fs));
        when(featureSetRepository.findById(fs.getId())).thenReturn(Optional.of(fs));
        when(featureSetRepository.findByParcelIdOrderByCreatedAtDesc(parcelId)).thenReturn(List.of(fs));
        when(featureSetRepository.findAll()).thenReturn(List.of(fs));
        when(parcelGuard.canAccessParcel(parcelId)).thenReturn(true);

        assertEquals(fs.getId(), assembler.getLatestFeatureSet(parcelId, LocalDate.of(2026, 8, 15)).id());
        assertEquals(fs.getId(), assembler.getById(fs.getId()).id());
        assertEquals(1, assembler.listByParcel(parcelId).size());
        assertEquals(1, assembler.listByParcel(null).size());
        assertTrue(assembler.exportCsv().contains("area_ha"));
        assertTrue(assembler.exportCsv().contains("olv5-morocco-realclimate-sim-v2.0"));
        assertThrows(ResourceNotFoundException.class, () -> assembler.getById(UUID.randomUUID()));
    }
}
