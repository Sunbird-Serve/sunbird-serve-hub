package org.sunbird.serve.hub.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.sunbird.serve.hub.verification.testadapters.TestAdaptersConfig;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Real Keycloak contract tests: a local Keycloak 26 container with two imported test realms
 * ({@code serve-test}, trusted by the Hub, and {@code serve-other}, not trusted). Tokens are
 * obtained from Keycloak over HTTP exactly as a calling service or user would. No production
 * realm, client or secret is involved; every secret here is test-only.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = "classpath:verification-test.properties")
@Import(TestAdaptersConfig.class)
public abstract class AbstractKeycloakIntegrationTest {

    public static final String IMAGE = "quay.io/keycloak/keycloak:26.0";
    public static final String HUB_CLIENT = "serve-hub";

    protected static final GenericContainer<?> KEYCLOAK = new GenericContainer<>(DockerImageName.parse(IMAGE))
            .withExposedPorts(8080)
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "test-only-admin-password")
            .withCopyFileToContainer(MountableFile.forClasspathResource("keycloak/serve-test-realm.json", 0644),
                    "/opt/keycloak/data/import/serve-test-realm.json")
            .withCopyFileToContainer(MountableFile.forClasspathResource("keycloak/serve-other-realm.json", 0644),
                    "/opt/keycloak/data/import/serve-other-realm.json")
            // The documented reference configuration, imported unchanged as realm "serve-reference".
            .withCopyFileToContainer(MountableFile.forHostPath(referenceRealm(), 0644),
                    "/opt/keycloak/data/import/serve-reference-realm.json")
            .withCommand("start-dev", "--import-realm")
            .waitingFor(Wait.forHttp("/realms/serve-other/.well-known/openid-configuration").forPort(8080)
                    .withStartupTimeout(Duration.ofMinutes(6)));

    static {
        KEYCLOAK.start();
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /** docs/keycloak/serve-hub-service-clients.example.json wrapped as a realm, nothing else added. */
    private static java.nio.file.Path referenceRealm() {
        try {
            com.fasterxml.jackson.databind.node.ObjectNode realm = (com.fasterxml.jackson.databind.node.ObjectNode)
                    new ObjectMapper().readTree(java.nio.file.Path.of("docs/keycloak/serve-hub-service-clients.example.json")
                            .toFile());
            realm.put("realm", "serve-reference");
            realm.put("enabled", true);
            realm.put("sslRequired", "none");
            java.nio.file.Path file = java.nio.file.Files.createTempFile("serve-reference-realm", ".json");
            new ObjectMapper().writeValue(file.toFile(), realm);
            return file;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Reads a client's generated secret through the Admin API (test Keycloak bootstrap admin). */
    protected static String generatedSecret(String realm, String clientId) {
        String admin = token("master", Map.of("grant_type", "password", "client_id", "admin-cli",
                "username", "admin", "password", "test-only-admin-password"));
        JsonNode clients = adminGet("/admin/realms/" + realm + "/clients?clientId=" + clientId, admin);
        String id = clients.get(0).get("id").asText();
        return adminGet("/admin/realms/" + realm + "/clients/" + id + "/client-secret", admin).get("value").asText();
    }

    private static JsonNode adminGet(String path, String adminToken) {
        try {
            HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create(keycloakUrl() + path))
                    .header("Authorization", "Bearer " + adminToken).build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) {
                throw new IllegalStateException("Keycloak admin request failed: HTTP " + r.statusCode());
            }
            return JSON.readTree(r.body());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @LocalServerPort
    protected int port;

    protected static String keycloakUrl() {
        return "http://localhost:" + KEYCLOAK.getMappedPort(8080);
    }

    protected static String issuer(String realm) {
        return keycloakUrl() + "/realms/" + realm;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", AbstractIntegrationTest.POSTGRES::getJdbcUrl);
        registry.add("DB_USERNAME", AbstractIntegrationTest.POSTGRES::getUsername);
        registry.add("DB_PASSWORD", AbstractIntegrationTest.POSTGRES::getPassword);
        registry.add("KEYCLOAK_ISSUER_URI", () -> issuer("serve-test"));
        registry.add("KEYCLOAK_AUDIENCE", () -> HUB_CLIENT);
        // Small tolerance so that expiry can be observed within the test; production keeps 60s.
        registry.add("KEYCLOAK_CLOCK_SKEW", () -> "1s");
        registry.add("REGISTRY_AUTH_MODE", () -> "UNAUTHENTICATED");
    }

    // ---- tokens from Keycloak --------------------------------------------------------------

    /** OAuth 2.0 client-credentials grant, as a calling service does it. */
    protected static String serviceToken(String realm, String clientId, String secret) {
        return token(realm, Map.of("grant_type", "client_credentials", "client_id", clientId, "client_secret", secret));
    }

    protected static String serviceToken(String clientId, String secret) {
        return serviceToken("serve-test", clientId, secret);
    }

    /** A signed-in person's token (password grant on a test-only public client). */
    protected static String userToken() {
        return userToken("serve-ui-test");
    }

    /** The test user's token issued through the given public client. */
    protected static String userToken(String clientId) {
        return token("serve-test", Map.of("grant_type", "password", "client_id", clientId,
                "username", "test.user", "password", "test-only-user-password"));
    }

    private static String token(String realm, Map<String, String> form) {
        String body = form.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(issuer(realm) + "/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Keycloak token request failed: HTTP " + response.statusCode());
            }
            return JSON.readTree(response.body()).get("access_token").asText();
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static JsonNode claims(String token) {
        try {
            return JSON.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- calls to the Hub ------------------------------------------------------------------

    protected record Reply(int status, String body) {
        public JsonNode json() {
            try {
                return JSON.readTree(body);
            } catch (IOException e) {
                throw new IllegalStateException("Not JSON: " + body, e);
            }
        }
    }

    protected Reply call(String method, String path, String bearer, String jsonBody, Map<String, String> headers) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/serve-hub" + path))
                .method(method, jsonBody == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(jsonBody));
        if (jsonBody != null) {
            b.header("Content-Type", "application/json");
        }
        if (bearer != null) {
            b.header("Authorization", "Bearer " + bearer);
        }
        headers.forEach(b::header);
        try {
            HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return new Reply(r.statusCode(), r.body());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    protected Reply get(String path, String bearer) {
        return call("GET", path, bearer, null, Map.of());
    }
}
