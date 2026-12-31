package org.sunbird.serve.hub;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.sunbird.serve.hub.support.TestKeycloak;

/**
 * Readiness follows PostgreSQL. Uses its own database container so that stopping it cannot affect
 * other tests. Keycloak and Serve RC are deliberately unreachable throughout, and neither probe
 * depends on them.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReadinessTest {

    static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    static {
        DB.start();
    }

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", DB::getJdbcUrl);
        registry.add("DB_USERNAME", DB::getUsername);
        registry.add("DB_PASSWORD", DB::getPassword);
        registry.add("KEYCLOAK_ISSUER_URI", () -> TestKeycloak.ISSUER);
        registry.add("KEYCLOAK_JWK_SET_URI", () -> "http://127.0.0.1:1/unreachable-keycloak");
        registry.add("KEYCLOAK_AUDIENCE", () -> TestKeycloak.AUDIENCE);
        registry.add("REGISTRY_BASE_URL", () -> "http://127.0.0.1:1/unreachable-registry/");
        registry.add("REGISTRY_AUTH_MODE", () -> "UNAUTHENTICATED");
    }

    private int status(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/serve-hub/actuator/health" + path)).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private String body(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/serve-hub/actuator/health" + path)).build();
        return new ObjectMapper().readTree(HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString()).body()).get("status").asText();
    }

    @Test
    void readinessFollowsPostgresWhileLivenessAndOtherDependenciesAreUnaffected() throws Exception {
        // Up, with Keycloak and Serve RC unreachable.
        assertThat(status("/liveness")).isEqualTo(200);
        assertThat(status("/readiness")).isEqualTo(200);
        assertThat(status("")).isEqualTo(200);

        DB.stop();
        Awaitility.await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofSeconds(1))
                .untilAsserted(() -> assertThat(status("/readiness")).isEqualTo(503));
        assertThat(body("/readiness")).isEqualTo("DOWN");
        assertThat(status("")).isEqualTo(503);
        // Liveness does not depend on the database: the process must not be restarted for a DB outage.
        assertThat(status("/liveness")).isEqualTo(200);
    }
}
