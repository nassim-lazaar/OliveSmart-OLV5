package ma.emsi.olivesmart.common.security;

import ma.emsi.olivesmart.common.exception.AccessDeniedParcelException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ParcelGuardTest {

    private final ParcelGuard guard = new ParcelGuard();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void setJwtAuth(String sub, String username, List<String> roles, Object parcelIds) {
        Map<String, Object> claims = parcelIds != null
                ? Map.of("sub", sub, "preferred_username", username, "parcel_ids", parcelIds)
                : Map.of("sub", sub, "preferred_username", username);
        Jwt jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(3600), Map.of("alg", "RS256"), claims);
        var authorities = roles.stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, authorities, username));
    }

    @Test
    void privilegedRolesCanAccessAnyParcel() {
        setJwtAuth("sub-agro", "agronomist1", List.of(OliveRoles.AGRONOMIST), null);
        UUID anyParcel = UUID.randomUUID();
        assertTrue(guard.isPrivileged());
        assertTrue(guard.hasRole(OliveRoles.AGRONOMIST));
        assertTrue(guard.canAccessParcel(anyParcel));
        assertDoesNotThrow(() -> guard.assertCanAccessParcel(anyParcel));
        assertEquals("agronomist1", guard.getCurrentUsername());
        assertEquals("sub-agro", guard.getCurrentUserId());
    }

    @Test
    void farmerCanAccessOnlyClaimedOrOwnedParcels() {
        UUID allowed = UUID.randomUUID();
        UUID forbidden = UUID.randomUUID();
        setJwtAuth("sub-f1", "farmer1", List.of(OliveRoles.FARMER), List.of(allowed.toString()));

        assertFalse(guard.isPrivileged());
        assertTrue(guard.canAccessParcel(allowed));
        assertFalse(guard.canAccessParcel(forbidden));
        assertTrue(guard.canAccessParcel(forbidden, "farmer1"));
        assertTrue(guard.canAccessParcel(forbidden, "sub-f1"));
        assertFalse(guard.canAccessParcel(forbidden, "otherFarmer"));
        assertThrows(AccessDeniedParcelException.class, () -> guard.assertCanAccessParcel(forbidden));
        assertThrows(AccessDeniedParcelException.class, () -> guard.assertCanAccessParcel(forbidden, "otherFarmer"));
        assertTrue(guard.getAuthorizedParcelIds().contains(allowed.toString()));
    }

    @Test
    void supportsCommaSeparatedParcelIdsClaim() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        setJwtAuth("sub-f1", "farmer1", List.of(OliveRoles.FARMER), p1 + ", " + p2);
        assertTrue(guard.canAccessParcel(p1));
        assertTrue(guard.canAccessParcel(p2));
    }

    @Test
    void handlesUnauthenticatedAndNullParcelAndNonJwtAuth() {
        assertFalse(guard.canAccessParcel(null));
        assertFalse(guard.canAccessParcel(UUID.randomUUID()));
        assertFalse(guard.isPrivileged());
        assertFalse(guard.hasRole(OliveRoles.ADMIN));
        assertEquals("system", guard.getCurrentUserId());
        assertEquals("system", guard.getCurrentUsername());

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("plain-user", "pw", List.of())
        );
        assertTrue(guard.getAuthorizedParcelIds().isEmpty());
        assertEquals("plain-user", guard.getCurrentUserId());
        assertEquals("plain-user", guard.getCurrentUsername());
    }
}
