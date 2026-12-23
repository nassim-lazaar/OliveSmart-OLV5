package ma.emsi.olivesmart.planning.service;

import ma.emsi.olivesmart.common.events.ForecastCompletedEvent;
import ma.emsi.olivesmart.common.events.HarvestValidatedEvent;
import ma.emsi.olivesmart.common.events.PlanGapDetectedEvent;
import ma.emsi.olivesmart.common.exception.ResourceNotFoundException;
import ma.emsi.olivesmart.common.security.ParcelGuard;
import ma.emsi.olivesmart.planning.domain.HarvestPlan;
import ma.emsi.olivesmart.planning.domain.ProcessedPlanningEvent;
import ma.emsi.olivesmart.planning.domain.Scenario;
import ma.emsi.olivesmart.planning.domain.ScenarioType;
import ma.emsi.olivesmart.planning.dto.CampaignPlanResponse;
import ma.emsi.olivesmart.planning.dto.ScenarioRequest;
import ma.emsi.olivesmart.planning.dto.ScenarioResponse;
import ma.emsi.olivesmart.planning.messaging.PlanningMessaging;
import ma.emsi.olivesmart.planning.repository.HarvestPlanRepository;
import ma.emsi.olivesmart.planning.repository.ProcessedPlanningEventRepository;
import ma.emsi.olivesmart.planning.repository.ScenarioRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class PlanningService {

    private static final Logger log = LoggerFactory.getLogger(PlanningService.class);

    private final ScenarioRepository scenarioRepository;
    private final HarvestPlanRepository planRepository;
    private final ProcessedPlanningEventRepository processedEventRepository;
    private final PlanningMessaging messaging;
    private final ParcelGuard parcelGuard;
    private final double gapAlertThresholdPct;
    private final double kgPerWorkerPerDay;
    private final int harvestDaysPerCampaign;
    private final double truckCapacityKg;

    public PlanningService(
            ScenarioRepository scenarioRepository,
            HarvestPlanRepository planRepository,
            ProcessedPlanningEventRepository processedEventRepository,
            PlanningMessaging messaging,
            ParcelGuard parcelGuard,
            @Value("${olivesmart.planning.gap-alert-threshold-pct:15.0}") double gapAlertThresholdPct,
            @Value("${olivesmart.planning.kg-per-worker-per-day:120.0}") double kgPerWorkerPerDay,
            @Value("${olivesmart.planning.harvest-days-per-campaign:15}") int harvestDaysPerCampaign,
            @Value("${olivesmart.planning.truck-capacity-kg:5000.0}") double truckCapacityKg
    ) {
        this.scenarioRepository = scenarioRepository;
        this.planRepository = planRepository;
        this.processedEventRepository = processedEventRepository;
        this.messaging = messaging;
        this.parcelGuard = parcelGuard;
        this.gapAlertThresholdPct = gapAlertThresholdPct;
        this.kgPerWorkerPerDay = kgPerWorkerPerDay;
        this.harvestDaysPerCampaign = harvestDaysPerCampaign;
        this.truckCapacityKg = truckCapacityKg;
    }

    @Transactional
    public List<ScenarioResponse> generateScenarios(ScenarioRequest request) {
        List<ScenarioResponse> results = new ArrayList<>();

        for (ScenarioType type : ScenarioType.values()) {
            Scenario scenario = getOrCreateScenarioForUpdate(request.campaign(), type);

            scenario.getPlans().clear();
            double totalKg = 0.0;

            for (ScenarioRequest.ParcelForecastInput p : request.parcels()) {
                double yieldKgHa = switch (type) {
                    case PRUDENT -> p.lowerKgHa() != null ? p.lowerKgHa() : p.estimateKgHa() * 0.85;
                    case MEDIAN -> p.estimateKgHa();
                    case OPTIMISTIC -> p.upperKgHa() != null ? p.upperKgHa() : p.estimateKgHa() * 1.15;
                };
                double expectedKg = round2(yieldKgHa * p.areaHa());
                totalKg += expectedKg;

                LocalDate plannedDate = p.plannedDate() != null
                        ? p.plannedDate()
                        : LocalDate.of(request.campaign(), 11, 15);
                String region = (p.region() != null && !p.region().isBlank()) ? p.region() : "Marrakech-Safi";

                scenario.getPlans().add(new HarvestPlan(
                        null, scenario, request.campaign(), p.parcelId(), region, p.areaHa(), plannedDate, expectedKg
                ));
            }

            recalculateScenarioResources(scenario, totalKg);
            Scenario saved = scenarioRepository.save(scenario);
            results.add(toResponse(saved));
        }

        return results;
    }

    public CampaignPlanResponse getCampaignPlans(int campaign) {
        List<Scenario> scenarios = scenarioRepository.findByCampaignOrderByTypeAsc(campaign);
        if (scenarios.isEmpty()) {
            throw new ResourceNotFoundException("No harvest planning scenarios found for campaign " + campaign);
        }

        List<ScenarioResponse> scenarioResponses = scenarios.stream()
                .map(this::toFilteredResponse)
                .toList();

        // Compute regional bias on MEDIAN scenario (mean gapPct per region)
        Map<String, List<Double>> regionGaps = new LinkedHashMap<>();
        scenarios.stream()
                .filter(s -> s.getType() == ScenarioType.MEDIAN)
                .flatMap(s -> s.getPlans().stream())
                .filter(p -> p.getGapPct() != null)
                .forEach(p -> regionGaps
                        .computeIfAbsent(p.getRegion() != null ? p.getRegion() : "Inconnue", k -> new ArrayList<>())
                        .add(p.getGapPct()));

        Map<String, Double> regionalBiasPct = new LinkedHashMap<>();
        regionGaps.forEach((region, gaps) -> {
            double avg = gaps.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
            regionalBiasPct.put(region, round2(avg));
        });

        return new CampaignPlanResponse(campaign, scenarioResponses, regionalBiasPct);
    }

    public List<ScenarioResponse> listAllScenarios() {
        return scenarioRepository.findAllByOrderByCampaignDescTypeAsc().stream()
                .map(this::toFilteredResponse)
                .toList();
    }

    @Transactional
    public void handleForecastCompleted(ForecastCompletedEvent event) {
        if (!"COMPLETED".equalsIgnoreCase(event.status())) {
            return;
        }
        String dedupKey = "planning:forecast.completed:" + event.jobId();
        if (processedEventRepository.existsById(dedupKey)) {
            return;
        }
        processedEventRepository.save(new ProcessedPlanningEvent(dedupKey));

        double resolvedAreaHa = (event.areaHa() != null && event.areaHa() > 0.0) ? event.areaHa() : 10.0;
        boolean usedDefaultArea = event.areaHa() == null || event.areaHa() <= 0.0;
        String resolvedRegion = (event.region() != null && !event.region().isBlank()) ? event.region() : "Inconnue";
        boolean usedDefaultRegion = event.region() == null || event.region().isBlank();

        for (ScenarioType type : ScenarioType.values()) {
            Scenario scenario = getOrCreateScenarioForUpdate(event.campaign(), type);

            double yieldKgHa = switch (type) {
                case PRUDENT -> event.lowerKgHa() != null ? event.lowerKgHa() : event.estimateKgHa() * 0.85;
                case MEDIAN -> event.estimateKgHa() != null ? event.estimateKgHa() : 0.0;
                case OPTIMISTIC -> event.upperKgHa() != null ? event.upperKgHa() : event.estimateKgHa() * 1.15;
            };

            HarvestPlan existing = scenario.getPlans().stream()
                    .filter(p -> p.getParcelId().equals(event.parcelId()))
                    .findFirst()
                    .orElse(null);

            if (existing != null) {
                existing.setExpectedKg(round2(yieldKgHa * existing.getAreaHa()));
                if (existing.getActualKg() != null && existing.getExpectedKg() > 0) {
                    existing.setGapPct(round2(((existing.getActualKg() - existing.getExpectedKg()) / existing.getExpectedKg()) * 100.0));
                }
            } else {
                if (usedDefaultArea || usedDefaultRegion) {
                    log.warn("Missing parcel metadata in forecast.completed for campaign={} parcelId={}; "
                                    + "using last-resort fallback (areaHa={} default={}, region='{}' default={})",
                            event.campaign(), event.parcelId(), resolvedAreaHa, usedDefaultArea, resolvedRegion, usedDefaultRegion);
                }
                scenario.getPlans().add(new HarvestPlan(
                        null, scenario, event.campaign(), event.parcelId(), resolvedRegion,
                        resolvedAreaHa, LocalDate.of(event.campaign(), 11, 15), round2(yieldKgHa * resolvedAreaHa)
                ));
            }

            double totalKg = scenario.getPlans().stream().mapToDouble(HarvestPlan::getExpectedKg).sum();
            recalculateScenarioResources(scenario, totalKg);
            scenarioRepository.save(scenario);
        }
        log.info("Updated planning scenarios for campaign={} parcelId={}", event.campaign(), event.parcelId());
    }

    @Transactional
    public void handleHarvestValidated(HarvestValidatedEvent event) {
        String dedupKey = "planning:harvest.validated:" + event.jobId();
        if (processedEventRepository.existsById(dedupKey)) {
            return;
        }
        processedEventRepository.save(new ProcessedPlanningEvent(dedupKey));

        List<HarvestPlan> plans = planRepository.findByCampaignAndParcelId(event.campaign(), event.parcelId());
        for (HarvestPlan plan : plans) {
            plan.setActualKg(event.quantityKg());
            double gapPct = plan.getExpectedKg() > 0
                    ? round2(((event.quantityKg() - plan.getExpectedKg()) / plan.getExpectedKg()) * 100.0)
                    : 0.0;
            plan.setGapPct(gapPct);
            planRepository.save(plan);

            // Emit gap alert only once on MEDIAN scenario when |gapPct| exceeds configured threshold
            if (plan.getScenario().getType() == ScenarioType.MEDIAN && Math.abs(gapPct) > gapAlertThresholdPct) {
                messaging.publishPlanGapDetected(new PlanGapDetectedEvent(
                        "gap-" + event.harvestId(),
                        plan.getId(),
                        event.parcelId(),
                        event.campaign(),
                        ScenarioType.MEDIAN.name(),
                        plan.getExpectedKg(),
                        event.quantityKg(),
                        gapPct,
                        event.validatedBy(),
                        MDC.get("traceId"),
                        Instant.now()
                ));
            }
        }
    }

    private Scenario getOrCreateScenarioForUpdate(int campaign, ScenarioType type) {
        scenarioRepository.insertIfAbsent(UUID.randomUUID(), campaign, type.name());
        return scenarioRepository.findByCampaignAndTypeForUpdate(campaign, type)
                .orElseThrow(() -> new IllegalStateException("Failed to load scenario after upsert for campaign=" + campaign + " type=" + type));
    }

    private void recalculateScenarioResources(Scenario scenario, double totalKg) {
        scenario.setTotalKg(round2(totalKg));
        int workerDays = (int) Math.ceil(totalKg / Math.max(1.0, kgPerWorkerPerDay));
        int workersRequired = (int) Math.ceil((double) workerDays / Math.max(1, harvestDaysPerCampaign));
        int truckTrips = (int) Math.ceil(totalKg / Math.max(1.0, truckCapacityKg));
        int cratesNeeded = (int) Math.ceil(totalKg / 25.0);

        scenario.setLaborNeeds(workersRequired);
        scenario.setLogistics(String.format(
                "%d ouvriers (%d jours-homme sur %d j), %d trajets camion (5t), %d caisses (25kg)",
                workersRequired, workerDays, harvestDaysPerCampaign, truckTrips, cratesNeeded
        ));
    }

    private ScenarioResponse toResponse(Scenario s) {
        List<ScenarioResponse.PlanItemDto> items = s.getPlans().stream()
                .map(p -> new ScenarioResponse.PlanItemDto(
                        p.getId(), p.getParcelId(), p.getRegion(), p.getAreaHa(),
                        p.getPlannedDate(), p.getExpectedKg(), p.getActualKg(), p.getGapPct()
                ))
                .toList();
        return new ScenarioResponse(s.getId(), s.getCampaign(), s.getType(),
                s.getTotalKg(), s.getLaborNeeds(), s.getLogistics(), items);
    }

    private ScenarioResponse toFilteredResponse(Scenario s) {
        List<ScenarioResponse.PlanItemDto> items = s.getPlans().stream()
                .filter(p -> parcelGuard.canAccessParcel(p.getParcelId()))
                .map(p -> new ScenarioResponse.PlanItemDto(
                        p.getId(), p.getParcelId(), p.getRegion(), p.getAreaHa(),
                        p.getPlannedDate(), p.getExpectedKg(), p.getActualKg(), p.getGapPct()
                ))
                .toList();
        return new ScenarioResponse(s.getId(), s.getCampaign(), s.getType(),
                s.getTotalKg(), s.getLaborNeeds(), s.getLogistics(), items);
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
