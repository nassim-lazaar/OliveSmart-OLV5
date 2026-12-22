package ma.emsi.olivesmart.common.security;

import ma.emsi.olivesmart.common.exception.AccessDeniedParcelException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Parcel-level authorization guard (Sprint 1 Section 7 & Sprint 2.7 ParcelGuard).
 * ADMIN, AGRONOMIST, and DATA_SCIENTIST have cross-parcel access;
 * FARMER is restricted to parcels declared in their JWT `parcel_ids` claim or owned by them.
 */
public class ParcelGuard {

    public boolean canAccessParcel(UUID parcelId) {
        if (parcelId == null) {
            return false;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return false;
        }
        if (hasAnyRole(auth, OliveRoles.ADMIN, OliveRoles.AGRONOMIST, OliveRoles.DATA_SCIENTIST)) {
            return true;
        }
        return getAuthorizedParcelIds(auth).contains(parcelId.toString());
    }

    public boolean canAccessParcel(UUID parcelId, String ownerId) {
        if (canAccessParcel(parcelId)) {
            return true;
        }
        String currentUser = getCurrentUsername();
        String currentSub = getCurrentUserId();
        return ownerId != null && (ownerId.equals(currentUser) || ownerId.equals(currentSub));
    }

    public void assertCanAccessParcel(UUID parcelId) {
        if (!canAccessParcel(parcelId)) {
            throw new AccessDeniedParcelException("Access denied to parcel " + parcelId);
        }
    }

    public void assertCanAccessParcel(UUID parcelId, String ownerId) {
        if (!canAccessParcel(parcelId, ownerId)) {
            throw new AccessDeniedParcelException("Access denied to parcel " + parcelId);
        }
    }

    public String getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            return jwtAuth.getToken().getSubject();
        }
        return auth != null ? auth.getName() : "system";
    }

    public String getCurrentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            String preferred = jwtAuth.getToken().getClaimAsString("preferred_username");
            return preferred != null ? preferred : jwtAuth.getToken().getSubject();
        }
        return auth != null ? auth.getName() : "system";
    }

    public boolean hasRole(String role) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && hasAnyRole(auth, role);
    }

    public boolean isPrivileged() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated()
                && hasAnyRole(auth, OliveRoles.ADMIN, OliveRoles.AGRONOMIST, OliveRoles.DATA_SCIENTIST);
    }

    public Set<String> getAuthorizedParcelIds() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return getAuthorizedParcelIds(auth);
    }

    private Set<String> getAuthorizedParcelIds(Authentication auth) {
        if (!(auth instanceof JwtAuthenticationToken jwtAuth)) {
            return Collections.emptySet();
        }
        Jwt jwt = jwtAuth.getToken();
        Object claim = jwt.getClaim("parcel_ids");
        Set<String> result = new HashSet<>();
        if (claim instanceof Collection<?> items) {
            for (Object item : items) {
                if (item != null) {
                    result.add(item.toString());
                }
            }
        } else if (claim instanceof String single && !single.isBlank()) {
            for (String part : single.split(",")) {
                result.add(part.trim());
            }
        }
        return result;
    }

    private boolean hasAnyRole(Authentication auth, String... roles) {
        Set<String> authorities = new HashSet<>();
        for (GrantedAuthority authority : auth.getAuthorities()) {
            authorities.add(authority.getAuthority());
        }
        for (String role : roles) {
            if (authorities.contains("ROLE_" + role.toUpperCase())) {
                return true;
            }
        }
        return false;
    }
}
