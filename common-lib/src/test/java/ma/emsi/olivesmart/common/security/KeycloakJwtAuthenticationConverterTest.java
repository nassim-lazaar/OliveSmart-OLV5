package ma.emsi.olivesmart.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class KeycloakJwtAuthenticationConverterTest {

    private final KeycloakJwtAuthenticationConverter converter = new KeycloakJwtAuthenticationConverter();

    @Test
    void extractsRealmAccessAndDirectRolesAndPreferredUsername() {
        Jwt jwt = new Jwt(
                "tok", Instant.now(), Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of(
                        "sub", "uuid-123",
                        "preferred_username", "agronomist1",
                        "realm_access", Map.of("roles", List.of("agronomist", "farmer")),
                        "roles", List.of("DATA_SCIENTIST")
                )
        );

        AbstractAuthenticationToken token = converter.convert(jwt);
        Set<String> auths = token.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());

        assertEquals("agronomist1", token.getName());
        assertTrue(auths.contains("ROLE_AGRONOMIST"));
        assertTrue(auths.contains("ROLE_FARMER"));
        assertTrue(auths.contains("ROLE_DATA_SCIENTIST"));
    }

    @Test
    void fallsBackToSubjectWhenPreferredUsernameMissing() {
        Jwt jwt = new Jwt(
                "tok", Instant.now(), Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of("sub", "uuid-fallback")
        );

        AbstractAuthenticationToken token = converter.convert(jwt);
        assertEquals("uuid-fallback", token.getName());
        assertTrue(token.getAuthorities().isEmpty());
    }
}
