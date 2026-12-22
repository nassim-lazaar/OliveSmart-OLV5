package ma.emsi.olivesmart.harvest.config;

import ma.emsi.olivesmart.harvest.domain.Harvest;
import ma.emsi.olivesmart.harvest.domain.HarvestStatus;
import ma.emsi.olivesmart.harvest.repository.HarvestRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Component
public class HarvestDataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(HarvestDataSeeder.class);
    private final HarvestRepository harvestRepository;

    public HarvestDataSeeder(HarvestRepository harvestRepository) {
        this.harvestRepository = harvestRepository;
    }

    @Override
    public void run(String... args) {
        if (harvestRepository.count() > 0) {
            return;
        }
        UUID p1 = UUID.fromString("11111111-1111-1111-1111-111111111101"); // 12.5 ha DRIP
        UUID p2 = UUID.fromString("11111111-1111-1111-1111-111111111102"); // 8.0 ha RAINFED
        UUID p3 = UUID.fromString("11111111-1111-1111-1111-111111111103"); // 15.0 ha MIXED

        harvestRepository.saveAll(List.of(
                new Harvest(null, p1, 2022, LocalDate.of(2022, 11, 18), 52500.0, 12.5, 4200.0, HarvestStatus.VALIDATED, "farmer1", Instant.now()),
                new Harvest(null, p1, 2023, LocalDate.of(2023, 11, 22), 36250.0, 12.5, 2900.0, HarvestStatus.VALIDATED, "farmer1", Instant.now()),
                new Harvest(null, p1, 2024, LocalDate.of(2024, 11, 15), 56875.0, 12.5, 4550.0, HarvestStatus.VALIDATED, "farmer1", Instant.now()),
                new Harvest(null, p1, 2025, LocalDate.of(2025, 11, 19), 41250.0, 12.5, 3300.0, HarvestStatus.VALIDATED, "farmer1", Instant.now()),
                new Harvest(null, p2, 2023, LocalDate.of(2023, 11, 28), 14400.0, 8.0, 1800.0, HarvestStatus.VALIDATED, "farmer1", Instant.now()),
                new Harvest(null, p2, 2024, LocalDate.of(2024, 11, 25), 20800.0, 8.0, 2600.0, HarvestStatus.VALIDATED, "farmer1", Instant.now()),
                new Harvest(null, p3, 2024, LocalDate.of(2024, 11, 12), 64500.0, 15.0, 4300.0, HarvestStatus.VALIDATED, "agronomist1", Instant.now()),
                new Harvest(null, p3, 2025, LocalDate.of(2025, 11, 14), 51000.0, 15.0, 3400.0, HarvestStatus.DECLARED, "agronomist1", null)
        ));
        log.info("Seeded historical Moroccan olive harvest records.");
    }
}
