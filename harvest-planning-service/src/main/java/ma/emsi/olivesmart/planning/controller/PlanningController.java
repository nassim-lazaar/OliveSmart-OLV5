package ma.emsi.olivesmart.planning.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import ma.emsi.olivesmart.planning.dto.CampaignPlanResponse;
import ma.emsi.olivesmart.planning.dto.ScenarioRequest;
import ma.emsi.olivesmart.planning.dto.ScenarioResponse;
import ma.emsi.olivesmart.planning.service.PlanningService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@Tag(name = "Harvest Planning", description = "Scénarios prudent/médian/optimiste, main-d'œuvre, logistique et suivi prévision vs réalisé")
public class PlanningController {

    private final PlanningService planningService;

    public PlanningController(PlanningService planningService) {
        this.planningService = planningService;
    }

    @PostMapping("/scenarios")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('AGRONOMIST','ADMIN')")
    @Operation(summary = "Générer les scénarios prudent / médian / optimiste pour une campagne")
    public List<ScenarioResponse> generateScenarios(@Valid @RequestBody ScenarioRequest request) {
        return planningService.generateScenarios(request);
    }

    @GetMapping("/scenarios")
    @Operation(summary = "Lister tous les scénarios de récolte")
    public List<ScenarioResponse> listScenarios() {
        return planningService.listAllScenarios();
    }

    @GetMapping("/plans/{campaign}")
    @Operation(summary = "Consulter les plans de récolte d'une campagne, les écarts et le biais par région")
    public CampaignPlanResponse getCampaignPlans(@PathVariable("campaign") int campaign) {
        return planningService.getCampaignPlans(campaign);
    }
}
