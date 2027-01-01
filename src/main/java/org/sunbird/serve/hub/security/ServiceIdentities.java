package org.sunbird.serve.hub.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Tells service tokens apart from User tokens, and reads a service's Serve Hub permissions.
 *
 * <p>A token is a <b>service token</b> only if Keycloak issued it with the client-credentials
 * grant to a service account. All three conditions must hold:
 * <ul>
 *   <li>the service-account claim ({@code client_id} by default) is present;</li>
 *   <li>it equals {@code azp}, the client the token was issued to;</li>
 *   <li>{@code preferred_username} is Keycloak's service-account username for that client,
 *       {@code service-account-<client id in lower case>}.</li>
 * </ul>
 * Tokens issued to people through any client fail these checks, even if a person was given a Hub
 * client role. The token has already passed signature, issuer, expiry, audience, {@code typ} and
 * subject validation.
 *
 * <p>Permissions are the roles in {@code resource_access.<Hub client>.roles}. Realm roles and
 * roles of other clients never grant Hub permissions.
 */
@Component
public class ServiceIdentities {

    private static final String SERVICE_ACCOUNT_PREFIX = "service-account-";

    private final String permissionsClientId;
    private final String serviceClientIdClaim;

    public ServiceIdentities(JwtProperties properties) {
        this.permissionsClientId = properties.effectivePermissionsClientId();
        this.serviceClientIdClaim = properties.serviceClientIdClaim();
    }

    public Optional<AuthenticatedService> resolve(Jwt jwt) {
        String clientId = jwt.getClaimAsString(serviceClientIdClaim);
        String authorizedParty = jwt.getClaimAsString("azp");
        String username = jwt.getClaimAsString("preferred_username");
        if (clientId == null || clientId.isBlank() || !clientId.equals(authorizedParty)
                || !(SERVICE_ACCOUNT_PREFIX + clientId.toLowerCase(java.util.Locale.ROOT)).equals(username)) {
            return Optional.empty();
        }
        return Optional.of(new AuthenticatedService(jwt.getClaimAsString("iss"), clientId, jwt.getSubject(),
                clientRoles(jwt)));
    }

    private Set<String> clientRoles(Jwt jwt) {
        Set<String> roles = new LinkedHashSet<>();
        Object resourceAccess = jwt.getClaims().get("resource_access");
        if (resourceAccess instanceof Map<?, ?> clients && clients.get(permissionsClientId) instanceof Map<?, ?> client
                && client.get("roles") instanceof Collection<?> values) {
            for (Object value : values) {
                if (value instanceof String role && !role.isBlank()) {
                    roles.add(role);
                }
            }
        }
        return roles;
    }
}
