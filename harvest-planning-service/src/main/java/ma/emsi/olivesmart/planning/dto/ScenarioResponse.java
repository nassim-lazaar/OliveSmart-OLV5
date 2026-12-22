package ma.emsi.olivesmart.planning.dto;

import ma.emsi.olivesmart.planning.domain.ScenarioType;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ScenarioResponse(
        UUID id,
        int campaign,
        ScenarioType type,
        double totalKg,
        int laborNeeds,
        String logistics,
        List<PlanItemDto> plans
) {
    public record PlanItemDto(
            UUID id,
            UUID parcelId,
            String region,
            double areaHa,
            LocalDate plannedDate,
            double expectedKg,
            Double actualKg,
            Double gapPct
    ) {
    }
}
