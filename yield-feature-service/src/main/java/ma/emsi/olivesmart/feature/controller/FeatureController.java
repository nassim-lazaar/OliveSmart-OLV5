package ma.emsi.olivesmart.feature.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import ma.emsi.olivesmart.feature.dto.FeatureSetRequest;
import ma.emsi.olivesmart.feature.dto.FeatureSetResponse;
import ma.emsi.olivesmart.feature.service.FeatureAssembler;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/feature-sets")
@Tag(name = "Feature Sets", description = "Assemblage temporel anti-fuite (NASA POWER, Sentinel-2, FAO WaPOR, Parcelle) et versionnement")
public class FeatureController {

    private final FeatureAssembler featureAssembler;

    public FeatureController(FeatureAssembler featureAssembler) {
        this.featureAssembler = featureAssembler;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('AGRONOMIST','DATA_SCIENTIST','ADMIN')")
    @Operation(summary = "Construire et versionner un vecteur de features anti-fuite (< forecastDate)")
    public FeatureSetResponse createFeatureSet(@Valid @RequestBody FeatureSetRequest request) {
        return featureAssembler.assembleFeatureSet(request);
    }

    @GetMapping
    @Operation(summary = "Consulter le dernier vecteur de features pour (parcelId, forecastDate) ou lister")
    public ResponseEntity<?> getFeatureSets(
            @RequestParam(required = false) UUID parcelId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate forecastDate
    ) {
        if (parcelId != null && forecastDate != null) {
            return ResponseEntity.ok(featureAssembler.getLatestFeatureSet(parcelId, forecastDate));
        }
        List<FeatureSetResponse> list = featureAssembler.listByParcel(parcelId);
        return ResponseEntity.ok(list);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consulter un FeatureSet par identifiant")
    public FeatureSetResponse getById(@PathVariable("id") UUID id) {
        return featureAssembler.getById(id);
    }

    @GetMapping(value = "/export", produces = "text/csv")
    @PreAuthorize("hasAnyRole('DATA_SCIENTIST','ADMIN')")
    @Operation(summary = "Exporter le dataset parcelle x campagne au format CSV")
    public ResponseEntity<String> exportDatasetCsv() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=olivesmart_feature_sets.csv")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(featureAssembler.exportCsv());
    }
}
