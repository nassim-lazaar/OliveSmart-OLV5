package ma.emsi.olivesmart.farm.config;

import ma.emsi.olivesmart.farm.domain.Farm;
import ma.emsi.olivesmart.farm.domain.IrrigationMode;
import ma.emsi.olivesmart.farm.domain.Parcel;
import ma.emsi.olivesmart.farm.dto.GeoJsonPolygonDto;
import ma.emsi.olivesmart.farm.mapper.FarmGeoMapper;
import ma.emsi.olivesmart.farm.repository.FarmRepository;
import ma.emsi.olivesmart.farm.repository.ParcelRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Ensures PostGIS spatial GIST index and seeds demo Moroccan olive farms/parcels
 * whose UUIDs match Keycloak farmer1's parcel_ids claim.
 */
@Component
public class FarmDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(FarmDataSeeder.class);

    private final FarmRepository farmRepository;
    private final ParcelRepository parcelRepository;
    private final FarmGeoMapper mapper;
    private final JdbcTemplate jdbcTemplate;

    public FarmDataSeeder(FarmRepository farmRepository,
                          ParcelRepository parcelRepository,
                          FarmGeoMapper mapper,
                          JdbcTemplate jdbcTemplate) {
        this.farmRepository = farmRepository;
        this.parcelRepository = parcelRepository;
        this.mapper = mapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void run(String... args) {
        try {
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_parcels_geometry_gist ON parcels USING GIST (geometry)");
        } catch (Exception e) {
            log.warn("Could not ensure PostGIS GIST index: {}", e.getMessage());
        }

        if (farmRepository.count() > 0) {
            return;
        }

        Farm haouzFarm = farmRepository.save(new Farm(
                UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1"),
                "Domaine Al Haouz",
                "Marrakech-Safi",
                "farmer1"
        ));
        Farm saissFarm = farmRepository.save(new Farm(
                UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2"),
                "Oliveraie Saïss",
                "Fes-Meknes",
                "agronomist1"
        ));

        parcelRepository.save(new Parcel(
                UUID.fromString("11111111-1111-1111-1111-111111111101"),
                haouzFarm,
                "Parcelle Ourika Nord",
                12.5,
                mapper.toJtsPolygon(new GeoJsonPolygonDto("Polygon", List.of(List.of(
                        List.of(-7.945, 31.495),
                        List.of(-7.938, 31.495),
                        List.of(-7.938, 31.500),
                        List.of(-7.945, 31.500),
                        List.of(-7.945, 31.495)
                )))),
                "Picholine Marocaine",
                18,
                IrrigationMode.DRIP,
                3125
        ));

        parcelRepository.save(new Parcel(
                UUID.fromString("11111111-1111-1111-1111-111111111102"),
                haouzFarm,
                "Parcelle Tahannaout Sud",
                8.0,
                mapper.toJtsPolygon(new GeoJsonPolygonDto("Polygon", List.of(List.of(
                        List.of(-7.960, 31.360),
                        List.of(-7.954, 31.360),
                        List.of(-7.954, 31.364),
                        List.of(-7.960, 31.364),
                        List.of(-7.960, 31.360)
                )))),
                "Haouzia",
                12,
                IrrigationMode.RAINFED,
                1440
        ));

        parcelRepository.save(new Parcel(
                UUID.fromString("11111111-1111-1111-1111-111111111103"),
                saissFarm,
                "Parcelle Meknès Plateau",
                15.0,
                mapper.toJtsPolygon(new GeoJsonPolygonDto("Polygon", List.of(List.of(
                        List.of(-5.555, 33.890),
                        List.of(-5.547, 33.890),
                        List.of(-5.547, 33.896),
                        List.of(-5.555, 33.896),
                        List.of(-5.555, 33.890)
                )))),
                "Menara",
                14,
                IrrigationMode.MIXED,
                3900
        ));

        log.info("Seeded 2 Moroccan demo farms and 3 PostGIS olive parcels.");
    }
}
