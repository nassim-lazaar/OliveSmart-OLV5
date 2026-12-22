package ma.emsi.olivesmart.harvest.client;

import java.util.UUID;

public record FarmParcelDto(
        UUID id,
        UUID farmId,
        String farmName,
        String region,
        String ownerId,
        String name,
        double areaHa,
        String variety,
        int ageYears,
        String irrigationMode,
        int treeCount
) {
}
