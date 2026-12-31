package org.sunbird.serve.hub.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.sunbird.serve.hub.registry.RegistryClient;
import org.sunbird.serve.hub.registry.RegistryClientConfig;
import org.sunbird.serve.hub.registry.RegistryProperties;
import org.sunbird.serve.hub.registry.RegistrySearch;

/**
 * LIVE: read-only calls against a real Serve RC. Excluded from {@code ./gradlew test}. Run with
 * {@code ./gradlew liveTest}. Never writes.
 *
 * <p>Required: LIVE_REGISTRY_BASE_URL (for example https://host/api/v1/) and LIVE_REGISTRY_ENTITY
 * (an entity to search, for example Agency). Optional: LIVE_REGISTRY_AUTH_TOKEN. Use a non-production
 * Registry.
 */
@Tag("live")
class LiveRegistryTest {

    private static String env(String name) {
        String v = System.getenv(name);
        assumeTrue(v != null && !v.isBlank(), name + " is not set; skipping live Registry test");
        return v;
    }

    @Test
    void searchAgainstRealRegistryReturnsAList() {
        String baseUrl = env("LIVE_REGISTRY_BASE_URL");
        String entity = env("LIVE_REGISTRY_ENTITY");
        String token = System.getenv("LIVE_REGISTRY_AUTH_TOKEN");
        boolean bearer = token != null && !token.isBlank();

        RegistryProperties props = new RegistryProperties(baseUrl, Duration.ofSeconds(5), Duration.ofSeconds(30), 2,
                new RegistryProperties.Auth(bearer ? RegistryProperties.AuthMode.BEARER
                        : RegistryProperties.AuthMode.UNAUTHENTICATED, token));
        RegistryClient client = new RegistryClient(
                RegistryClientConfig.buildRestClient(props, new ObjectMapper()), 2, Duration.ofMillis(200));

        JsonNode result = client.search(entity, new RegistrySearch(0, 1, null));

        assertThat(result.isArray()).isTrue();
    }
}
