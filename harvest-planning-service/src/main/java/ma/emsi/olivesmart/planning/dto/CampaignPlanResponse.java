package ma.emsi.olivesmart.planning.dto;

import java.util.List;
import java.util.Map;

public record CampaignPlanResponse(
        int campaign,
        List<ScenarioResponse> scenarios,
        Map<String, Double> regionalBiasPct
) {
}
