package ma.emsi.olivesmart.farm.dto;

import ma.emsi.olivesmart.farm.domain.IrrigationMode;

import java.util.UUID;

public record ParcelResponse(
        UUID id,
        UUID farmId,
        String farmName,
        String region,
        String ownerId,
        String name,
        double areaHa,
        GeoJsonPolygonDto geometry,
        double centroidLat,
        double centroidLon,
        String variety,
        int ageYears,
        IrrigationMode irrigationMode,
        int treeCount,
        double treeDensityPerHa
) {
}
