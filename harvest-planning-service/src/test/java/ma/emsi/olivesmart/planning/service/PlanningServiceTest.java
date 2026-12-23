package ma.emsi.olivesmart.planning.service;

import ma.emsi.olivesmart.common.events.ForecastCompletedEvent;
import ma.emsi.olivesmart.common.events.HarvestValidatedEvent;
import ma.emsi.olivesmart.common.events.PlanGapDetectedEvent;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.planning.domain.HarvestPlan;
import ma.emsi.olivesmart.planning.domain.Scenario;
import ma.emsi.olivesmart.planning.domain.ScenarioType;
import ma.emsi.olivesmart.planning.dto.CampaignPlanResponse;
import ma.emsi.olivesmart.planning.dto.ScenarioRequest;
import ma.emsi.olivesmart.planning.dto.ScenarioResponse;
import ma.emsi.olivesmart.planning.messaging.PlanningMessaging;
import ma.emsi.olivesmart.planning.repository.HarvestPlanRepository;
import ma.emsi.olivesmart.planning.repository.ProcessedPlanningEventRepository;
import ma.emsi.olivesmart.planning.repository.ScenarioRepository;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlanningServiceTest {

    @Mock private ScenarioRepository scenarioRepository;
    @Mock private HarvestPlanRepository planRepository;
    @Mock private ProcessedPlanningEventRepository processedEventRepository;
    @Mock private PlanningMessaging messaging;
    @Mock private ParcelGuard parcelGuard;

    private PlanningService service;
    private UUID parcelId;

    @BeforeEach
    void setUp() {
        service = new PlanningService(
                scenarioRepository, planRepository, processedEventRepository,
                messaging, parcelGuard, 15.0, 120.0, 15, 5000.0
        );
        parcelId = UUID.randomUUID();
    }

    @Test
    void generatesThreeScenariosIdempotentlyUsingAtomicUpsert() {
        for (ScenarioType t : ScenarioType.values()) {
            Scenario s = new Scenario(UUID.randomUUID(), 2026, t, 0.0, 0, "");
            when(scenarioRepository.findByCampaignAndTypeForUpdate(2026, t)).thenReturn(Optional.of(s));
        }
        when(scenarioRepository.save(any(Scenario.class))).thenAnswer(inv -> inv.getArgument(0));

        ScenarioRequest req = new ScenarioRequest(2026, List.of(
                new ScenarioRequest.ParcelForecastInput(parcelId, "Marrakech-Safi", 10.0, 4000.0, 3000.0, 5000.0, LocalDate.of(2026, 11, 15))
        ));
        List<ScenarioResponse> results = service.generateScenarios(req);
        assertEquals(3, results.size());
        verify(scenarioRepository, times(3)).insertIfAbsent(any(UUID.class), eq(2026), anyString());

        double medianKg = results.stream().filter(r -> r.type() == ScenarioType.MEDIAN).findFirst().orElseThrow().totalKg();
        assertEquals(40000.0, medianKg);
    }

    @Test
    void computesCampaignPlansAndRegionalBiasAndHandlesMissing() {
        Scenario median = new Scenario(UUID.randomUUID(), 2026, ScenarioType.MEDIAN, 40000.0, 23, "logistics");
        HarvestPlan hp = new HarvestPlan(UUID.randomUUID(), median, 2026, parcelId, "Marrakech-Safi", 10.0, LocalDate.of(2026, 11, 15), 40000.0);
        hp.setActualKg(30000.0);
        hp.setGapPct(-25.0);
        median.getPlans().add(hp);

        when(scenarioRepository.findByCampaignOrderByTypeAsc(2026)).thenReturn(List.of(median));
        when(scenarioRepository.findAllByOrderByCampaignDescTypeAsc()).thenReturn(List.of(median));
        when(parcelGuard.canAccessParcel(parcelId)).thenReturn(true);

        CampaignPlanResponse plan = service.getCampaignPlans(2026);
        assertEquals(-25.0, plan.regionalBiasPct().get("Marrakech-Safi"));
        assertEquals(1, service.listAllScenarios().size());

        when(scenarioRepository.findByCampaignOrderByTypeAsc(2099)).thenReturn(List.of());
        assertThrows(ResourceNotFoundException.class, () -> service.getCampaignPlans(2099));
    }

    @Test
    void handlesForecastCompletedAndHarvestValidatedWithGapAlert() {
        ForecastCompletedEvent fc = new ForecastCompletedEvent(
                "fc-1", "COMPLETED", UUID.randomUUID(), parcelId, 2026, "s3://u",
                4000.0, 3000.0, 5000.0, 0.9, List.of(), Map.of(),
                "catboost-v2", "olv5-morocco-realclimate-sim-v2.0", 100L, null, "agronomist1", "t", Instant.now()
        );
        when(processedEventRepository.existsById("planning:forecast.completed:fc-1")).thenReturn(false);
        for (ScenarioType t : ScenarioType.values()) {
            when(scenarioRepository.findByCampaignAndTypeForUpdate(2026, t))
                    .thenReturn(Optional.of(new Scenario(UUID.randomUUID(), 2026, t, 0.0, 0, "")));
        }
        service.handleForecastCompleted(fc);
        verify(scenarioRepository, times(3)).save(any(Scenario.class));

        Scenario median = new Scenario(UUID.randomUUID(), 2026, ScenarioType.MEDIAN, 40000.0, 20, "log");
        HarvestPlan hp = new HarvestPlan(UUID.randomUUID(), median, 2026, parcelId, "Marrakech-Safi", 10.0, LocalDate.of(2026, 11, 15), 40000.0);
        HarvestValidatedEvent hv = new HarvestValidatedEvent(
                "hv-1", UUID.randomUUID(), parcelId, 2026, 25000.0, 10.0, 2500.0, "agronomist1", "t", Instant.now()
        );
        when(processedEventRepository.existsById("planning:harvest.validated:hv-1")).thenReturn(false);
        when(planRepository.findByCampaignAndParcelId(2026, parcelId)).thenReturn(List.of(hp));

        service.handleHarvestValidated(hv);
        assertEquals(-37.5, hp.getGapPct());
        verify(messaging).publishPlanGapDetected(any(PlanGapDetectedEvent.class));
    }

    @Test
    void propagatesRealAreaHaAndRegionFromForecastCompletedEvent() {
        UUID newParcelId = UUID.randomUUID();
        ForecastCompletedEvent fc = new ForecastCompletedEvent(
                "fc-meta", "COMPLETED", UUID.randomUUID(), newParcelId, 2026, "s3://u",
                3000.0, 2500.0, 3500.0, 0.9, List.of(), Map.of(),
                "catboost-v2", "olv5-morocco-realclimate-sim-v2.0", 90L, null, "agronomist1", "t", Instant.now(),
                18.5, "Fes-Meknes"
        );
        Scenario median = new Scenario(UUID.randomUUID(), 2026, ScenarioType.MEDIAN, 0.0, 0, "");
        when(processedEventRepository.existsById("planning:forecast.completed:fc-meta")).thenReturn(false);
        when(scenarioRepository.findByCampaignAndTypeForUpdate(2026, ScenarioType.PRUDENT))
                .thenReturn(Optional.of(new Scenario(UUID.randomUUID(), 2026, ScenarioType.PRUDENT, 0.0, 0, "")));
        when(scenarioRepository.findByCampaignAndTypeForUpdate(2026, ScenarioType.MEDIAN))
                .thenReturn(Optional.of(median));
        when(scenarioRepository.findByCampaignAndTypeForUpdate(2026, ScenarioType.OPTIMISTIC))
                .thenReturn(Optional.of(new Scenario(UUID.randomUUID(), 2026, ScenarioType.OPTIMISTIC, 0.0, 0, "")));

        service.handleForecastCompleted(fc);

        assertEquals(1, median.getPlans().size());
        HarvestPlan created = median.getPlans().get(0);
        assertEquals(18.5, created.getAreaHa());
        assertEquals("Fes-Meknes", created.getRegion());
        assertEquals(55500.0, created.getExpectedKg());
    }
}
