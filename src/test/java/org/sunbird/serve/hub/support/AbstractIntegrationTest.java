package org.sunbird.serve.hub.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Mocked-integration base class: the real application on a random port with
 * <ul>
 *   <li>a real PostgreSQL (Testcontainers),</li>
 *   <li>a local JWKS server standing in for Keycloak ({@link TestKeycloak}),</li>
 *   <li>a local fake standing in for Serve RC ({@link FakeHttpServer}).</li>
 * </ul>
 * Containers and servers are shared by all subclasses and live for the whole test JVM.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AbstractIntegrationTest {

    protected static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
                    .withDatabaseName("serve_hub")
                    .withUsername("serve_hub")
                    .withPassword("test-only-password");
    protected static final TestKeycloak KEYCLOAK = new TestKeycloak();
    protected static final FakeHttpServer REGISTRY = new FakeHttpServer();

    static {
        POSTGRES.start();
    }

    @LocalServerPort
    protected int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", POSTGRES::getJdbcUrl);
        registry.add("DB_USERNAME", POSTGRES::getUsername);
        registry.add("DB_PASSWORD", POSTGRES::getPassword);
        registry.add("KEYCLOAK_ISSUER_URI", () -> TestKeycloak.ISSUER);
        registry.add("KEYCLOAK_JWK_SET_URI", KEYCLOAK::jwkSetUri);
        registry.add("KEYCLOAK_AUDIENCE", () -> TestKeycloak.AUDIENCE);
        registry.add("REGISTRY_BASE_URL", () -> REGISTRY.url() + "/api/v1/");
        registry.add("REGISTRY_READ_TIMEOUT", () -> "1s");
        registry.add("REGISTRY_AUTH_MODE", () -> "BEARER");
        registry.add("REGISTRY_AUTH_TOKEN", () -> "test-registry-token");
    }

    protected String url(String path) {
        return "http://localhost:" + port + "/api/v1/serve-hub" + path;
    }

    public record Reply(int status, java.net.http.HttpHeaders headers, String body) {
        public com.fasterxml.jackson.databind.JsonNode json() {
            try {
                return new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Response is not JSON: " + body, e);
            }
        }
    }

    protected Reply get(String path, String bearerToken) {
        return call("GET", path, bearerToken, null);
    }

    protected Reply call(String method, String path, String bearerToken, String jsonBody) {
        try {
            java.net.http.HttpRequest.Builder b = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url(path)))
                    .method(method, jsonBody == null
                            ? java.net.http.HttpRequest.BodyPublishers.noBody()
                            : java.net.http.HttpRequest.BodyPublishers.ofString(jsonBody));
            if (jsonBody != null) {
                b.header("Content-Type", "application/json");
            }
            if (bearerToken != null) {
                b.header("Authorization", "Bearer " + bearerToken);
            }
            java.net.http.HttpResponse<String> r = java.net.http.HttpClient.newHttpClient()
                    .send(b.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
            return new Reply(r.statusCode(), r.headers(), r.body());
        } catch (java.io.IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
