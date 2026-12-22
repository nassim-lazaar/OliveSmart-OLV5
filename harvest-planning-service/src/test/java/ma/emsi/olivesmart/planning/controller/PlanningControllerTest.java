package ma.emsi.olivesmart.planning.controller;

import ma.emsi.olivesmart.planning.domain.ScenarioType;
import ma.emsi.olivesmart.planning.dto.CampaignPlanResponse;
import ma.emsi.olivesmart.planning.dto.ScenarioRequest;
import ma.emsi.olivesmart.planning.dto.ScenarioResponse;
import ma.emsi.olivesmart.planning.service.PlanningService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlanningControllerTest {

    @Mock private PlanningService service;
    @InjectMocks private PlanningController controller;

    @Test
    void delegatesAllEndpointsToPlanningService() {
        ScenarioRequest req = new ScenarioRequest(2026, List.of());
        ScenarioResponse res = new ScenarioResponse(UUID.randomUUID(), 2026, ScenarioType.MEDIAN, 1000.0, 2, "log", List.of());
        CampaignPlanResponse plan = new CampaignPlanResponse(2026, List.of(res), Map.of());

        when(service.generateScenarios(req)).thenReturn(List.of(res));
        when(service.listAllScenarios()).thenReturn(List.of(res));
        when(service.getCampaignPlans(2026)).thenReturn(plan);

        assertEquals(1, controller.generateScenarios(req).size());
        assertEquals(1, controller.listScenarios().size());
        assertEquals(plan, controller.getCampaignPlans(2026));
    }
}
