package ma.emsi.olivesmart.farm.dto;

import jakarta.validation.constraints.*;
import ma.emsi.olivesmart.farm.domain.IrrigationMode;

import java.util.UUID;

public record ParcelRequest(
        @NotNull UUID farmId,
        @NotBlank @Size(max = 120) String name,
        @Positive double areaHa,
        @NotNull GeoJsonPolygonDto geometry,
        @NotBlank @Size(max = 80) String variety,
        @Min(0) @Max(500) int ageYears,
        @NotNull IrrigationMode irrigationMode,
        @Min(1) int treeCount
) {
}
