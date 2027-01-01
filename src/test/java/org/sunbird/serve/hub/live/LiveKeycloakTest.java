package org.sunbird.serve.hub.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.sunbird.serve.hub.security.AuthenticatedIdentity;
import org.sunbird.serve.hub.security.JwtProperties;
import org.sunbird.serve.hub.security.SecurityConfig;

/**
 * LIVE: validates a real access token issued by a real Keycloak realm with the Hub's decoder.
 * Excluded from {@code ./gradlew test}. Run with {@code ./gradlew liveTest}.
 *
 * <p>Required environment: LIVE_KEYCLOAK_ISSUER_URI, LIVE_KEYCLOAK_AUDIENCE and
 * LIVE_KEYCLOAK_ACCESS_TOKEN (a short-lived token for a test account). The tests are skipped when
 * they are not set. The token is never printed.
 */
@Tag("live")
class LiveKeycloakTest {

    private static String env(String name) {
        String v = System.getenv(name);
        assumeTrue(v != null && !v.isBlank(), name + " is not set; skipping live Keycloak test");
        return v;
    }

    @Test
    void realKeycloakTokenPassesTheHubDecoder() {
        String issuer = env("LIVE_KEYCLOAK_ISSUER_URI");
        String audience = env("LIVE_KEYCLOAK_AUDIENCE");
        String token = env("LIVE_KEYCLOAK_ACCESS_TOKEN");

        JwtProperties props = new JwtProperties(issuer, null, audience, Duration.ofSeconds(5), Duration.ofSeconds(5),
                Duration.ofSeconds(60), null, "client_id");
        Jwt jwt = new SecurityConfig().jwtDecoder(props, new RestTemplateBuilder()).decode(token);

        AuthenticatedIdentity identity = AuthenticatedIdentity.from(jwt);
        assertThat(identity.issuer()).isEqualTo(issuer);
        assertThat(identity.subject()).isNotBlank();
    }
}
