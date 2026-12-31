package org.sunbird.serve.hub.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sunbird.serve.hub.support.FakeHttpServer;
import org.sunbird.serve.hub.support.FakeHttpServer.Response;

/** Mocked Serve RC: every response here comes from a local fake, not from a real Registry. */
class RegistryClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static FakeHttpServer rc;

    @BeforeAll
    static void start() {
        rc = new FakeHttpServer();
    }

    @AfterAll
    static void stop() {
        rc.close();
    }

    @BeforeEach
    void reset() {
        rc.reset();
    }

    private RegistryClient client(String baseUrl, Duration readTimeout, int readAttempts,
            RegistryProperties.Auth auth) {
        RegistryProperties props = new RegistryProperties(baseUrl, Duration.ofSeconds(2), readTimeout,
                readAttempts, auth);
        return new RegistryClient(RegistryClientConfig.buildRestClient(props, MAPPER), readAttempts, Duration.ZERO);
    }

    private RegistryClient client() {
        return client(rc.url() + "/api/v1/", Duration.ofSeconds(2), 2,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.UNAUTHENTICATED, null));
    }

    // ---- success ----------------------------------------------------------------------------

    @Test
    void getReturnsRecord() {
        rc.respondWith(Response.json(200, "{\"osid\":\"1-abc\",\"status\":\"Active\"}"));

        JsonNode record = client().get("Users", "1-abc");

        assertThat(record.get("osid").asText()).isEqualTo("1-abc");
        assertThat(rc.requests()).hasSize(1);
        assertThat(rc.requests().get(0).method()).isEqualTo("GET");
        assertThat(rc.requests().get(0).path()).isEqualTo("/api/v1/Users/1-abc");
    }

    @Test
    void baseUrlWorksWithAndWithoutTrailingSlash() {
        rc.respondWith(Response.json(200, "{}"));
        client(rc.url() + "/api/v1", Duration.ofSeconds(2), 1,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.UNAUTHENTICATED, null)).get("Agency", "1-a");
        client(rc.url() + "/api/v1/", Duration.ofSeconds(2), 1,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.UNAUTHENTICATED, null)).get("Agency", "1-a");
        assertThat(rc.requests()).extracting(FakeHttpServer.Request::path)
                .containsExactly("/api/v1/Agency/1-a", "/api/v1/Agency/1-a");
    }

    @Test
    void searchPostsFiltersAndReturnsList() throws Exception {
        rc.respondWith(Response.json(200, "[{\"osid\":\"1-a\"},{\"osid\":\"1-b\"}]"));

        JsonNode result = client().search("Users", RegistrySearch.whereEquals("status", "Active", 10));

        assertThat(result).hasSize(2);
        FakeHttpServer.Request sent = rc.requests().get(0);
        assertThat(sent.method()).isEqualTo("POST");
        assertThat(sent.path()).isEqualTo("/api/v1/Users/search");
        assertThat(MAPPER.readTree(sent.body()).toString())
                .isEqualTo("{\"offset\":0,\"limit\":10,\"filters\":{\"status\":{\"eq\":\"Active\"}}}");
    }

    @Test
    void searchWithNoMatchesReturnsEmptyList() {
        rc.respondWith(Response.json(200, "[]"));
        assertThat(client().search("Users", RegistrySearch.whereEquals("x", "y", 1))).isEmpty();
    }

    @Test
    void createReturnsOsidAndOmitsNullFields() throws Exception {
        rc.respondWith(Response.json(200,
                "{\"params\":{\"status\":\"SUCCESSFUL\"},\"result\":{\"Users\":{\"osid\":\"1-new\"}}}"));
        Map<String, Object> body = new HashMap<>();
        body.put("name", "A");
        body.put("nickname", null);

        String osid = client().create("Users", body);

        assertThat(osid).isEqualTo("1-new");
        FakeHttpServer.Request sent = rc.requests().get(0);
        assertThat(sent.method()).isEqualTo("POST");
        assertThat(sent.path()).isEqualTo("/api/v1/Users");
        assertThat(MAPPER.readTree(sent.body()).has("nickname")).isFalse();
        assertThat(sent.headers().get("content-type")).startsWith("application/json");
    }

    @Test
    void updateSendsPut() {
        rc.respondWith(Response.json(200, "{\"params\":{\"status\":\"SUCCESSFUL\"}}"));
        client().update("Users", "1-abc", Map.of("name", "B"));
        assertThat(rc.requests().get(0).method()).isEqualTo("PUT");
        assertThat(rc.requests().get(0).path()).isEqualTo("/api/v1/Users/1-abc");
    }

    @Test
    void bearerAuthHeaderIsSentOnlyWhenConfigured() {
        rc.respondWith(Response.json(200, "{}"));
        client().get("Users", "1-a");
        client(rc.url() + "/api/v1/", Duration.ofSeconds(2), 1,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.BEARER, "tok-123")).get("Users", "1-a");

        assertThat(rc.requests().get(0).headers()).doesNotContainKey("authorization");
        assertThat(rc.requests().get(1).headers()).containsEntry("authorization", "Bearer tok-123");
    }

    // ---- failure mapping --------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({
            "400, REJECTED", "401, UNAUTHORIZED", "403, FORBIDDEN", "404, NOT_FOUND", "409, CONFLICT",
            "422, REJECTED", "408, TIMEOUT", "504, TIMEOUT", "502, UNAVAILABLE", "503, UNAVAILABLE",
            "500, UPSTREAM_ERROR", "418, UPSTREAM_ERROR"})
    void mapsHttpStatusOnWrite(int status, RegistryException.Type type) {
        rc.respondWith(Response.json(status, "{\"error\":\"patient-record-detail\"}"));

        assertThatThrownBy(() -> client().create("Users", Map.of("a", "b")))
                .isInstanceOfSatisfying(RegistryException.class, e -> {
                    assertThat(e.getType()).isEqualTo(type);
                    assertThat(e.getUpstreamStatus()).isEqualTo(status);
                    assertThat(e.getMessage()).doesNotContain("patient-record-detail");
                });
    }

    @Test
    void connectionRefusedIsUnavailable() {
        RegistryClient dead = client("http://127.0.0.1:1/api/v1/", Duration.ofSeconds(1), 1,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.UNAUTHENTICATED, null));
        assertThatThrownBy(() -> dead.get("Users", "1-a"))
                .isInstanceOfSatisfying(RegistryException.class,
                        e -> assertThat(e.getType()).isEqualTo(RegistryException.Type.UNAVAILABLE));
    }

    @Test
    void slowResponseIsTimeout() {
        rc.respondWith(Response.delayed(200, "{}", 2000));
        RegistryClient fast = client(rc.url() + "/api/v1/", Duration.ofMillis(300), 1,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.UNAUTHENTICATED, null));
        assertThatThrownBy(() -> fast.get("Users", "1-a"))
                .isInstanceOfSatisfying(RegistryException.class,
                        e -> assertThat(e.getType()).isEqualTo(RegistryException.Type.TIMEOUT));
    }

    @Test
    void nonJsonBodyIsInvalidResponse() {
        rc.respondWith(Response.json(200, "<html>not json</html>"));
        assertThatThrownBy(() -> client().get("Users", "1-a"))
                .isInstanceOfSatisfying(RegistryException.class,
                        e -> assertThat(e.getType()).isEqualTo(RegistryException.Type.INVALID_RESPONSE));
    }

    @Test
    void searchThatDoesNotReturnAListIsInvalidResponse() {
        rc.respondWith(Response.json(200, "{\"not\":\"a list\"}"));
        assertThatThrownBy(() -> client().search("Users", RegistrySearch.whereEquals("a", "b", 1)))
                .isInstanceOfSatisfying(RegistryException.class,
                        e -> assertThat(e.getType()).isEqualTo(RegistryException.Type.INVALID_RESPONSE));
    }

    @Test
    void createWithoutOsidIsInvalidResponse() {
        rc.respondWith(Response.json(200, "{\"params\":{\"status\":\"SUCCESSFUL\"},\"result\":{}}"));
        assertThatThrownBy(() -> client().create("Users", Map.of("a", "b")))
                .isInstanceOfSatisfying(RegistryException.class,
                        e -> assertThat(e.getType()).isEqualTo(RegistryException.Type.INVALID_RESPONSE));
    }

    @Test
    void unsuccessfulStatusInsideA200BodyIsNeverReportedAsSuccess() {
        rc.respondWith(Response.json(200, "{\"params\":{\"status\":\"UNSUCCESSFUL\",\"errmsg\":\"x\"}}"));
        assertThatThrownBy(() -> client().update("Users", "1-a", Map.of("a", "b")))
                .isInstanceOfSatisfying(RegistryException.class,
                        e -> assertThat(e.getType()).isEqualTo(RegistryException.Type.UPSTREAM_ERROR));
    }

    // ---- retry policy -----------------------------------------------------------------------

    @Test
    void readsAreRetriedOnUnavailable() {
        int[] calls = {0};
        rc.respondWith(r -> ++calls[0] == 1 ? Response.json(503, "{}") : Response.json(200, "{\"osid\":\"1-a\"}"));

        assertThat(client().get("Users", "1-a").get("osid").asText()).isEqualTo("1-a");
        assertThat(rc.requests()).hasSize(2);
    }

    @Test
    void readRetriesAreBounded() {
        rc.respondWith(Response.json(503, "{}"));
        assertThatThrownBy(() -> client().get("Users", "1-a")).isInstanceOf(RegistryException.class);
        assertThat(rc.requests()).hasSize(2);
    }

    @Test
    void readsAreNotRetriedForClientErrors() {
        rc.respondWith(Response.json(404, "{}"));
        assertThatThrownBy(() -> client().get("Users", "1-a")).isInstanceOf(RegistryException.class);
        assertThat(rc.requests()).hasSize(1);
    }

    @Test
    void createIsNeverRetriedAfterUnavailable() {
        rc.respondWith(Response.json(503, "{}"));
        assertThatThrownBy(() -> client().create("Users", Map.of("a", "b"))).isInstanceOf(RegistryException.class);
        assertThat(rc.requests()).hasSize(1);
    }

    @Test
    void updateIsNeverRetriedAfterTimeout() throws Exception {
        rc.respondWith(Response.delayed(200, "{}", 2000));
        RegistryClient fast = client(rc.url() + "/api/v1/", Duration.ofMillis(300), 3,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.UNAUTHENTICATED, null));
        assertThatThrownBy(() -> fast.update("Users", "1-a", Map.of("a", "b")))
                .isInstanceOfSatisfying(RegistryException.class,
                        e -> assertThat(e.getType()).isEqualTo(RegistryException.Type.TIMEOUT));
        // The fake server may record the request slightly after the client gave up on a loaded machine.
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(rc.requests()).hasSize(1));
        Thread.sleep(600);
        assertThat(rc.requests()).as("no retry after the timeout").hasSize(1);
    }

    // ---- input and configuration safety -----------------------------------------------------

    @ParameterizedTest
    @CsvSource({"'../admin'", "'Users/../x'", "'Users?x=1'", "''", "'1Users'"})
    void rejectsUnsafeEntityNames(String entity) {
        assertThatThrownBy(() -> client().get(entity, "1-a")).isInstanceOf(IllegalArgumentException.class);
        assertThat(rc.requests()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"'../x'", "'a/b'", "'a b'", "'a?b'"})
    void rejectsUnsafeRecordIds(String id) {
        assertThatThrownBy(() -> client().get("Users", id)).isInstanceOf(IllegalArgumentException.class);
        assertThat(rc.requests()).isEmpty();
    }

    @Test
    void ambiguousOrMissingAuthConfigurationNeverFallsBackToUnauthenticated() {
        var bearer = RegistryProperties.AuthMode.BEARER;
        var none = RegistryProperties.AuthMode.UNAUTHENTICATED;
        for (RegistryProperties.Auth bad : new RegistryProperties.Auth[] {
                new RegistryProperties.Auth(null, null),
                new RegistryProperties.Auth(null, "token"),
                new RegistryProperties.Auth(bearer, null),
                new RegistryProperties.Auth(bearer, ""),
                new RegistryProperties.Auth(bearer, "has space"),
                new RegistryProperties.Auth(bearer, "line\r\nInjected: header"),
                new RegistryProperties.Auth(none, "token-but-mode-says-none")}) {
            assertThatThrownBy(() -> client(rc.url(), Duration.ofSeconds(1), 1, bad))
                    .as("auth %s", bad.mode())
                    .isInstanceOf(IllegalStateException.class);
        }
        assertThatCode(() -> client(rc.url(), Duration.ofSeconds(1), 1,
                new RegistryProperties.Auth(none, null))).doesNotThrowAnyException();
    }

    @Test
    void tooManyRequestsIsRetriableUnavailable() {
        int[] calls = {0};
        rc.respondWith(r -> ++calls[0] == 1 ? Response.json(429, "{}") : Response.json(200, "{}"));
        client().get("Users", "1-a");
        assertThat(rc.requests()).hasSize(2);
    }

    @Test
    void bearerModeWithoutTokenFailsFast() {
        assertThatThrownBy(() -> client(rc.url(), Duration.ofSeconds(1), 1,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.BEARER, " ")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void tokenIsNotPrintedByToString() {
        assertThat(new RegistryProperties.Auth(RegistryProperties.AuthMode.BEARER, "super-secret").toString())
                .doesNotContain("super-secret");
        assertThatCode(() -> new RegistryProperties("x", Duration.ZERO, Duration.ZERO, 1,
                new RegistryProperties.Auth(RegistryProperties.AuthMode.UNAUTHENTICATED, null)).toString())
                .doesNotThrowAnyException();
    }
}
