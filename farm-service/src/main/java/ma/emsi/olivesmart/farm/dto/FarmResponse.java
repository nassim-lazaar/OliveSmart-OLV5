package ma.emsi.olivesmart.farm.dto;

import java.util.UUID;

public record FarmResponse(
        UUID id,
        String name,
        String region,
        String ownerId
) {
}
