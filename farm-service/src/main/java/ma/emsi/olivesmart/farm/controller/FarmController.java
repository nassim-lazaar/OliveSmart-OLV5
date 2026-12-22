package ma.emsi.olivesmart.farm.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import ma.emsi.olivesmart.farm.dto.FarmRequest;
import ma.emsi.olivesmart.farm.dto.FarmResponse;
import ma.emsi.olivesmart.farm.dto.ParcelRequest;
import ma.emsi.olivesmart.farm.dto.ParcelResponse;
import ma.emsi.olivesmart.farm.service.FarmService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@Tag(name = "Farms & Parcels", description = "Référentiel des exploitations, parcelles PostGIS et inventaire d'arbres")
public class FarmController {

    private final FarmService farmService;

    public FarmController(FarmService farmService) {
        this.farmService = farmService;
    }

    @PostMapping("/farms")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','AGRONOMIST','FARMER')")
    @Operation(summary = "Créer une exploitation agricole")
    public FarmResponse createFarm(@Valid @RequestBody FarmRequest request) {
        return farmService.createFarm(request);
    }

    @GetMapping("/farms")
    @Operation(summary = "Lister les exploitations accessibles")
    public List<FarmResponse> listFarms() {
        return farmService.listFarms();
    }

    @PostMapping("/parcels")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','AGRONOMIST','FARMER')")
    @Operation(summary = "Créer une parcelle avec géométrie GeoJSON / PostGIS")
    public ParcelResponse createParcel(@Valid @RequestBody ParcelRequest request) {
        return farmService.createParcel(request);
    }

    @GetMapping("/parcels")
    @Operation(summary = "Lister les parcelles accessibles")
    public List<ParcelResponse> listParcels() {
        return farmService.listParcels();
    }

    @GetMapping("/parcels/{id}")
    @Operation(summary = "Consulter une parcelle par ID (contrôle d'accès parcelle)")
    public ParcelResponse getParcel(@PathVariable("id") UUID id) {
        return farmService.getParcelById(id);
    }

    @GetMapping("/farms/{id}/parcels")
    @Operation(summary = "Lister les parcelles d'une exploitation")
    public List<ParcelResponse> getParcelsByFarm(@PathVariable("id") UUID farmId) {
        return farmService.getParcelsByFarm(farmId);
    }
}
