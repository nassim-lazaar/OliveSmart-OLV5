package ma.emsi.olivesmart.forecast.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import ma.emsi.olivesmart.forecast.dto.ForecastRequestDto;
import ma.emsi.olivesmart.forecast.dto.ForecastResponse;
import ma.emsi.olivesmart.forecast.dto.ForecastStatusDto;
import ma.emsi.olivesmart.forecast.service.ForecastOrchestrator;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/yield-forecasts")
@Tag(name = "Yield Forecasts", description = "Orchestration asynchrone de l'inférence ML, intervalles de prédiction et explications SHAP")
public class ForecastController {

    private final ForecastOrchestrator orchestrator;

    public ForecastController(ForecastOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAnyRole('AGRONOMIST','DATA_SCIENTIST','ADMIN')")
    @Operation(summary = "Demander une prévision de rendement (asynchrone 202 Accepted)")
    public ForecastStatusDto requestForecast(@Valid @RequestBody ForecastRequestDto request) {
        return orchestrator.submitForecast(request);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consulter une prévision, son intervalle de confiance et ses variables explicatives SHAP")
    public ForecastResponse getForecast(@PathVariable("id") UUID id) {
        return orchestrator.getForecast(id);
    }

    @GetMapping
    @Operation(summary = "Lister l'historique des prévisions (filtrable par parcelId ou campaign)")
    public List<ForecastResponse> listForecasts(
            @RequestParam(required = false) UUID parcelId,
            @RequestParam(required = false) Integer campaign
    ) {
        return orchestrator.listForecasts(parcelId, campaign);
    }
}
