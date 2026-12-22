package ma.emsi.olivesmart.farm.dto;

import java.util.List;

/**
 * Standard GeoJSON Polygon representation (coordinates = [ring[point[lon, lat]]]).
 */
public record GeoJsonPolygonDto(
        String type,
        List<List<List<Double>>> coordinates
) {
}
