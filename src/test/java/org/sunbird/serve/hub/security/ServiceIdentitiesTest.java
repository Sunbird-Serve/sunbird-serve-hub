package org.sunbird.serve.hub.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Unit tests of the service/User distinction and permission reading, with hand-built claims. */
class ServiceIdentitiesTest {

    static final JwtProperties PROPS = new JwtProperties("https://kc/realms/serve", null, "serve-hub",
            Duration.ofSeconds(5), Duration.ofSeconds(5), Duration.ofSeconds(60), null, "client_id");
    final ServiceIdentities identities = new ServiceIdentities(PROPS);
    final ServiceAccess access = new ServiceAccess(identities);

    static Jwt.Builder base() {
        return Jwt.withTokenValue("t").header("alg", "RS256").issuer("https://kc/realms/serve").subject("s-1")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).claim("typ", "Bearer");
    }

    static Jwt service(String clientId, List<String> hubRoles) {
        return base().claim("azp", clientId).claim("client_id", clientId)
                .claim("preferred_username", "service-account-" + clientId)
                .claim("resource_access", Map.of("serve-hub", Map.of("roles", hubRoles))).build();
    }

    @Test
    void recognisesAKeycloakServiceAccountTokenAndItsHubRoles() {
        AuthenticatedService s = identities.resolve(service("serve-volunteering", List.of("verification-consumer")))
                .orElseThrow();
        assertThat(s.clientId()).isEqualTo("serve-volunteering");
        assertThat(s.issuer()).isEqualTo("https://kc/realms/serve");
        assertThat(s.permissions()).containsExactly("verification-consumer");
    }

    @Test
    void userTokensAreNeverServicesEvenWithHubRoles() {
        Jwt user = base().claim("azp", "serve-ui").claim("preferred_username", "someone")
                .claim("resource_access", Map.of("serve-hub", Map.of("roles", List.of("verification-consumer")))).build();
        assertThat(identities.resolve(user)).isEmpty();
    }

    @Test
    void forgedOrInconsistentServiceClaimsAreRejected() {
        // client_id added to a user token by a custom mapper, but azp and username are the user's.
        assertThat(identities.resolve(base().claim("azp", "serve-ui").claim("client_id", "serve-volunteering")
                .claim("preferred_username", "someone").build())).isEmpty();
        // client_id differs from azp.
        assertThat(identities.resolve(base().claim("azp", "serve-need").claim("client_id", "serve-volunteering")
                .claim("preferred_username", "service-account-serve-volunteering").build())).isEmpty();
        // Username is not the service account of that client.
        assertThat(identities.resolve(base().claim("azp", "serve-volunteering").claim("client_id", "serve-volunteering")
                .claim("preferred_username", "service-account-serve-need").build())).isEmpty();
        assertThat(identities.resolve(base().claim("azp", "serve-volunteering").claim("client_id", "serve-volunteering")
                .build())).as("no username").isEmpty();
    }

    @Test
    void aUserTokenWithEveryServiceClaimForgedByMappersIsStillNotAService() {
        // A misconfigured user client whose hardcoded-claim mappers emit client_id = azp and a
        // service-account preferred_username. The login session claim cannot be removed by a mapper.
        Jwt forged = base().claim("azp", "serve-ui").claim("client_id", "serve-ui")
                .claim("preferred_username", "service-account-serve-ui").claim("sid", "a-session")
                .claim("resource_access", Map.of("serve-hub", Map.of("roles", List.of("verification-consumer")))).build();
        assertThat(identities.resolve(forged)).isEmpty();
        for (String sessionClaim : List.of("sid", "session_state")) {
            for (String value : List.of("a-session", "")) {
                Jwt jwt = base().claim("azp", "svc").claim("client_id", "svc")
                        .claim("preferred_username", "service-account-svc").claim(sessionClaim, value).build();
                assertThat(identities.resolve(jwt)).as(sessionClaim + "=" + value).isEmpty();
            }
        }
    }

    @Test
    void preferredUsernameAloneIsNeverEnough() {
        assertThat(identities.resolve(base().claim("azp", "serve-volunteering")
                .claim("preferred_username", "service-account-serve-volunteering").build())).isEmpty();
    }

    @Test
    void onlyHubClientRolesArePermissions() {
        Jwt jwt = base().claim("azp", "svc").claim("client_id", "svc").claim("preferred_username", "service-account-svc")
                .claim("realm_access", Map.of("roles", List.of("verification-consumer", "sAdmin")))
                .claim("resource_access", Map.of("serve-need", Map.of("roles", List.of("verification-consumer")))).build();
        assertThat(identities.resolve(jwt).orElseThrow().permissions()).isEmpty();
    }

    @Test
    void mixedCaseClientIdsMatchKeycloaksLowerCaseServiceAccountName() {
        Jwt jwt = base().claim("azp", "Serve-Volunteering").claim("client_id", "Serve-Volunteering")
                .claim("preferred_username", "service-account-serve-volunteering").build();
        assertThat(identities.resolve(jwt)).isPresent();
    }

    @Test
    void serviceAccessRequiresAServiceWithThePermission() {
        // As the resource server creates it: authenticated, with (scope) authorities.
        var ok = new JwtAuthenticationToken(service("serve-volunteering", List.of("verification-consumer")), List.of());
        assertThat(access.requirePermission(ok, "verification-consumer").clientId()).isEqualTo("serve-volunteering");
        var unauthenticated = new JwtAuthenticationToken(service("serve-volunteering", List.of("verification-consumer")));
        assertThatThrownBy(() -> access.requirePermission(unauthenticated, "verification-consumer"))
                .as("an unauthenticated token is never accepted").isInstanceOf(AccessDeniedException.class);
        var noRole = new JwtAuthenticationToken(service("serve-need", List.of()), List.of());
        assertThatThrownBy(() -> access.requirePermission(noRole, "verification-consumer"))
                .isInstanceOf(AccessDeniedException.class).hasMessage("Access is denied");
        assertThatThrownBy(() -> access.requirePermission(new TestingAuthenticationToken("x", "y"), "verification-consumer"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> access.requirePermission(null, "verification-consumer"))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void permissionsClientDefaultsToTheAudienceAndCanBeOverridden() {
        assertThat(PROPS.effectivePermissionsClientId()).isEqualTo("serve-hub");
        var custom = new JwtProperties("https://kc/realms/serve", null, "hub-api", Duration.ofSeconds(5),
                Duration.ofSeconds(5), Duration.ofSeconds(60), "serve-hub", "client_id");
        assertThat(custom.effectivePermissionsClientId()).isEqualTo("serve-hub");
        assertThatThrownBy(() -> new JwtProperties("i", null, "a", Duration.ofSeconds(5), Duration.ofSeconds(5),
                Duration.ofMinutes(6), null, "client_id")).isInstanceOf(IllegalArgumentException.class);
    }
}
