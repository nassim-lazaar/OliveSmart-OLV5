package ma.emsi.olivesmart.farm.mapper;

import ma.emsi.olivesmart.common.exception.BusinessRuleException;
import ma.emsi.olivesmart.farm.domain.Farm;
import ma.emsi.olivesmart.farm.domain.IrrigationMode;
import ma.emsi.olivesmart.farm.domain.Parcel;
import ma.emsi.olivesmart.farm.dto.FarmResponse;
import ma.emsi.olivesmart.farm.dto.GeoJsonPolygonDto;
import ma.emsi.olivesmart.farm.dto.ParcelResponse;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Polygon;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FarmGeoMapperTest {

    private final FarmGeoMapper mapper = new FarmGeoMapper();

    @Test
    void convertsValidAndUnclosedGeoJsonPolygonAndBack() {
        GeoJsonPolygonDto unclosed = new GeoJsonPolygonDto("Polygon", List.of(List.of(
                List.of(-7.9, 31.6),
                List.of(-7.8, 31.6),
                List.of(-7.8, 31.7),
                List.of(-7.9, 31.7)
        )));

        Polygon poly = mapper.toJtsPolygon(unclosed);
        assertEquals(4326, poly.getSRID());
        assertTrue(poly.isValid());
        assertEquals(5, poly.getExteriorRing().getCoordinates().length);

        GeoJsonPolygonDto back = mapper.toGeoJson(poly);
        assertEquals("Polygon", back.type());
        assertEquals(5, back.coordinates().get(0).size());
        assertNull(mapper.toGeoJson(null));
    }

    @Test
    void rejectsInvalidGeoJsonPolygons() {
        assertThrows(BusinessRuleException.class, () -> mapper.toJtsPolygon(null));
        assertThrows(BusinessRuleException.class, () -> mapper.toJtsPolygon(new GeoJsonPolygonDto("Polygon", List.of())));
        assertThrows(BusinessRuleException.class, () -> mapper.toJtsPolygon(new GeoJsonPolygonDto("Polygon", List.of(List.of(
                List.of(-7.9, 31.6), List.of(-7.8, 31.6)
        )))));
        assertThrows(BusinessRuleException.class, () -> mapper.toJtsPolygon(new GeoJsonPolygonDto("Polygon", List.of(List.of(
                List.of(-7.9), List.of(-7.8, 31.6), List.of(-7.8, 31.7), List.of(-7.9, 31.6)
        )))));
    }

    @Test
    void mapsFarmAndParcelResponsesWithCentroidAndDefaultFallback() {
        Farm farm = new Farm(UUID.randomUUID(), "Domaine Atlas", "Marrakech-Safi", "farmer1");
        FarmResponse farmRes = mapper.toFarmResponse(farm);
        assertEquals("Domaine Atlas", farmRes.name());

        Polygon poly = mapper.toJtsPolygon(new GeoJsonPolygonDto("Polygon", List.of(List.of(
                List.of(-8.0, 31.5), List.of(-7.9, 31.5), List.of(-7.9, 31.6), List.of(-8.0, 31.6), List.of(-8.0, 31.5)
        ))));
        Parcel parcel = new Parcel(UUID.randomUUID(), farm, "P1", 10.0, poly, "Haouzia", 12, IrrigationMode.DRIP, 2500);
        ParcelResponse pr = mapper.toParcelResponse(parcel);
        assertEquals(250.0, pr.treeDensityPerHa());
        assertEquals(31.55, pr.centroidLat(), 0.01);
        assertEquals(-7.95, pr.centroidLon(), 0.01);

        Parcel noGeom = new Parcel(UUID.randomUUID(), farm, "P2", 0.0, null, "Menara", 10, IrrigationMode.RAINFED, 1000);
        ParcelResponse prFallback = mapper.toParcelResponse(noGeom);
        assertEquals(31.6295, prFallback.centroidLat(), 0.001);
        assertEquals(0.0, prFallback.treeDensityPerHa());
    }
}
