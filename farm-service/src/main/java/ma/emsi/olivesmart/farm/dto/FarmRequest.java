package ma.emsi.olivesmart.farm.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record FarmRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Size(max = 80) String region,
        @Size(max = 64) String ownerId
) {
}
