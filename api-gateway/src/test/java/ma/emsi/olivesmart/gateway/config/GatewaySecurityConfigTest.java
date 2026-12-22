package ma.emsi.olivesmart.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class GatewaySecurityConfigTest {

    private final GatewaySecurityConfig config = new GatewaySecurityConfig();

    @Test
    void buildsCorsConfigurationForLocalhost3000() {
        CorsConfigurationSource source = config.corsConfigurationSource();
        CorsConfiguration cors = source.getCorsConfiguration(
                MockServerWebExchange.from(MockServerHttpRequest.get("/api/farms"))
        );

        assertNotNull(cors);
        assertTrue(cors.getAllowedOrigins().contains("http://localhost:3000"));
        assertTrue(cors.getAllowedOrigins().contains("http://127.0.0.1:3000"));
        assertTrue(cors.getAllowedMethods().contains("POST"));
        assertTrue(Boolean.TRUE.equals(cors.getAllowCredentials()));
    }

    @Test
    void buildsReactiveSecurityFilterChain() {
        ServerHttpSecurity http = ServerHttpSecurity.http();
        // Configure decoder indirectly by verifying chain construction succeeds with mock context
        SecurityWebFilterChain chain = config.springSecurityFilterChain(
                http.oauth2ResourceServer(o -> o.jwt(j -> j.jwtDecoder(mock(ReactiveJwtDecoder.class))))
        );
        assertNotNull(chain);
    }

    @Test
    @SuppressWarnings("unchecked")
    void reactiveJwtConverterExtractsRealmAndDirectRoles() throws Exception {
        Method m = GatewaySecurityConfig.class.getDeclaredMethod("reactiveKeycloakJwtConverter");
        m.setAccessible(true);
        Converter<Jwt, Mono<AbstractAuthenticationToken>> converter =
                (Converter<Jwt, Mono<AbstractAuthenticationToken>>) m.invoke(config);

        Jwt jwt = new Jwt(
                "tok", Instant.now(), Instant.now().plusSeconds(600),
                Map.of("alg", "RS256"),
                Map.of(
                        "sub", "u-1",
                        "preferred_username", "datascientist1",
                        "realm_access", Map.of("roles", List.of("DATA_SCIENTIST")),
                        "roles", List.of("farmer")
                )
        );
        AbstractAuthenticationToken auth = converter.convert(jwt).block();
        assertNotNull(auth);
        assertEquals("datascientist1", auth.getName());
        var names = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        assertTrue(names.contains("ROLE_DATA_SCIENTIST"));
        assertTrue(names.contains("ROLE_FARMER"));
    }
}
