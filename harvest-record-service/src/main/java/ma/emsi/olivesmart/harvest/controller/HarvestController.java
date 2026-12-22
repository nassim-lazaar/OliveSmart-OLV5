package ma.emsi.olivesmart.harvest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import ma.emsi.olivesmart.harvest.domain.HarvestStatus;
import ma.emsi.olivesmart.harvest.dto.HarvestRequest;
import ma.emsi.olivesmart.harvest.dto.HarvestResponse;
import ma.emsi.olivesmart.harvest.service.HarvestService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@Tag(name = "Harvest Records", description = "Déclaration des récoltes, contrôle de plausibilité kg/ha et validation agronomique")
public class HarvestController {

    private final HarvestService harvestService;

    public HarvestController(HarvestService harvestService) {
        this.harvestService = harvestService;
    }

    @PostMapping("/harvests")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('FARMER','AGRONOMIST','ADMIN')")
    @Operation(summary = "Déclarer une récolte (vérification parcelle + plausibilité kg/ha)")
    public HarvestResponse declareHarvest(@Valid @RequestBody HarvestRequest request) {
        return harvestService.declareHarvest(request);
    }

    @GetMapping("/harvests")
    @Operation(summary = "Lister les récoltes filtrées par statut ou campagne")
    public List<HarvestResponse> listHarvests(
            @RequestParam(required = false) HarvestStatus status,
            @RequestParam(required = false) Integer campaign
    ) {
        return harvestService.listHarvests(status, campaign);
    }

    @GetMapping("/parcels/{id}/harvests")
    @Operation(summary = "Consulter l'historique des récoltes d'une parcelle")
    public List<HarvestResponse> getHarvestsByParcel(@PathVariable("id") UUID parcelId) {
        return harvestService.getHarvestsByParcel(parcelId);
    }

    @PutMapping("/harvests/{id}/validate")
    @PreAuthorize("hasAnyRole('AGRONOMIST','ADMIN')")
    @Operation(summary = "Valider une récolte et publier l'événement harvest.validated")
    public HarvestResponse validateHarvest(@PathVariable("id") UUID harvestId) {
        return harvestService.validateHarvest(harvestId);
    }

    @PutMapping("/harvests/{id}/reject")
    @PreAuthorize("hasAnyRole('AGRONOMIST','ADMIN')")
    @Operation(summary = "Rejeter une récolte déclarée")
    public HarvestResponse rejectHarvest(
            @PathVariable("id") UUID harvestId,
            @RequestParam(required = false) String reason
    ) {
        return harvestService.rejectHarvest(harvestId, reason);
    }
}
