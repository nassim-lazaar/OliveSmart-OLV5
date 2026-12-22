package ma.emsi.olivesmart.farm.mapper;

import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.farm.domain.Farm;
import ma.emsi.olivesmart.farm.domain.Parcel;
import ma.emsi.olivesmart.farm.dto.FarmResponse;
import ma.emsi.olivesmart.farm.dto.GeoJsonPolygonDto;
import ma.emsi.olivesmart.farm.dto.ParcelResponse;
import org.locationtech.jts.geom.*;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class FarmGeoMapper {

    private static final GeometryFactory GEOMETRY_FACTORY =
            new GeometryFactory(new PrecisionModel(), 4326);

    public FarmResponse toFarmResponse(Farm farm) {
        return new FarmResponse(farm.getId(), farm.getName(), farm.getRegion(), farm.getOwnerId());
    }

    public Polygon toJtsPolygon(GeoJsonPolygonDto dto) {
        if (dto == null || dto.coordinates() == null || dto.coordinates().isEmpty()) {
            throw new BusinessRuleException("GeoJSON Polygon coordinates are required");
        }
        List<List<Double>> outerRing = dto.coordinates().get(0);
        if (outerRing == null || outerRing.size() < 4) {
            throw new BusinessRuleException("Polygon exterior ring must contain at least 4 coordinates");
        }
        Coordinate[] coords = new Coordinate[outerRing.size()];
        for (int i = 0; i < outerRing.size(); i++) {
            List<Double> pt = outerRing.get(i);
            if (pt == null || pt.size() < 2) {
                throw new BusinessRuleException("Each GeoJSON point must have [longitude, latitude]");
            }
            coords[i] = new Coordinate(pt.get(0), pt.get(1));
        }
        // Auto-close ring if caller omitted closing coordinate
        if (!coords[0].equals2D(coords[coords.length - 1])) {
            Coordinate[] closed = new Coordinate[coords.length + 1];
            System.arraycopy(coords, 0, closed, 0, coords.length);
            closed[coords.length] = coords[0];
            coords = closed;
        }
        LinearRing shell = GEOMETRY_FACTORY.createLinearRing(coords);
        Polygon polygon = GEOMETRY_FACTORY.createPolygon(shell, null);
        polygon.setSRID(4326);
        if (!polygon.isValid()) {
            throw new BusinessRuleException("Invalid polygon geometry");
        }
        return polygon;
    }

    public GeoJsonPolygonDto toGeoJson(Polygon polygon) {
        if (polygon == null) {
            return null;
        }
        Coordinate[] coords = polygon.getExteriorRing().getCoordinates();
        List<List<Double>> ring = new ArrayList<>(coords.length);
        for (Coordinate c : coords) {
            ring.add(List.of(c.x, c.y));
        }
        return new GeoJsonPolygonDto("Polygon", List.of(ring));
    }

    public ParcelResponse toParcelResponse(Parcel parcel) {
        double centroidLat = 31.6295; // Default Marrakech latitude if geometry absent
        double centroidLon = -7.9811;
        if (parcel.getGeometry() != null && !parcel.getGeometry().isEmpty()) {
            Point centroid = parcel.getGeometry().getCentroid();
            centroidLon = centroid.getX();
            centroidLat = centroid.getY();
        }
        double density = parcel.getAreaHa() > 0 ? Math.round((parcel.getTreeCount() / parcel.getAreaHa()) * 100.0) / 100.0 : 0.0;
        return new ParcelResponse(
                parcel.getId(),
                parcel.getFarm().getId(),
                parcel.getFarm().getName(),
                parcel.getFarm().getRegion(),
                parcel.getFarm().getOwnerId(),
                parcel.getName(),
                parcel.getAreaHa(),
                toGeoJson(parcel.getGeometry()),
                centroidLat,
                centroidLon,
                parcel.getVariety(),
                parcel.getAgeYears(),
                parcel.getIrrigationMode(),
                parcel.getTreeCount(),
                density
        );
    }
}
