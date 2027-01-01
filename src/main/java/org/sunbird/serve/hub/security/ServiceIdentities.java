package org.sunbird.serve.hub.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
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
 *       {@code service-account-<client id in lower case>};</li>
 *   <li>there is no login-session claim ({@code sid} or {@code session_state}). Keycloak 26 puts
 *       {@code sid} in every token issued through a person's login and none in client-credentials
 *       tokens. A protocol mapper can add claims but cannot remove this one.</li>
 * </ul>
 * Tokens issued to people through any client fail these checks, even if a person was given a Hub
 * client role, and even if a misconfigured client adds {@code client_id} and a service-account
 * {@code preferred_username} with hardcoded-claim mappers. No single claim, and in particular not
 * {@code preferred_username}, is treated as proof of service identity. The token has already passed
 * signature, issuer, expiry, audience, {@code typ} and subject validation.
 *
 * <p>This relies on the Keycloak configuration assumptions in the README ("Trusted Keycloak
 * configuration").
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
                || !(SERVICE_ACCOUNT_PREFIX + clientId.toLowerCase(Locale.ROOT)).equals(username)
                || hasUserSession(jwt)) {
            return Optional.empty();
        }
        return Optional.of(new AuthenticatedService(jwt.getClaimAsString("iss"), clientId, jwt.getSubject(),
                clientRoles(jwt)));
    }

    /** Any value, even an empty one, marks a token issued inside a person's login session. */
    private static boolean hasUserSession(Jwt jwt) {
        return jwt.hasClaim("sid") || jwt.hasClaim("session_state");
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
