package org.sunbird.serve.hub.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sunbird.serve.hub.support.AbstractIntegrationTest;
import org.sunbird.serve.hub.support.FakeHttpServer.Response;

/** Mocked integration: error format, correlation IDs and Registry failure mapping at the API edge. */
class ErrorHandlingIntegrationTest extends AbstractIntegrationTest {

    @BeforeEach
    void resetRegistry() {
        REGISTRY.reset();
    }

    @Test
    void unknownPathForAuthenticatedCallerIsStandard404() {
        Reply reply = get("/does-not-exist", KEYCLOAK.validToken());
        assertThat(reply.status()).isEqualTo(404);
        JsonNode body = reply.json();
        assertThat(body.get("code").asText()).isEqualTo("NOT_FOUND");
        assertThat(body.get("status").asInt()).isEqualTo(404);
        assertThat(body.get("path").asText()).isEqualTo("/api/v1/serve-hub/does-not-exist");
        assertThat(body.has("timestamp")).isTrue();
    }

    @Test
    void validationFailureListsFieldsButNotValues() {
        Reply reply = call("POST", "/test-only/validated", KEYCLOAK.validToken(), "{\"name\":\"\"}");
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.json().get("code").asText()).isEqualTo("VALIDATION_FAILED");
        assertThat(reply.json().at("/violations/0/field").asText()).isEqualTo("name");
    }

    @Test
    void malformedBodyIsBadRequestWithoutParserDetail() {
        Reply reply = call("POST", "/test-only/validated", KEYCLOAK.validToken(), "{not json secret-value");
        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.body()).doesNotContain("secret-value");
    }

    @Test
    void unsupportedMethodIs405() {
        assertThat(call("DELETE", "/auth/identity", KEYCLOAK.validToken(), null).status()).isEqualTo(405);
    }

    @Test
    void unexpectedExceptionIsGeneric500() {
        Reply reply = get("/test-only/boom", KEYCLOAK.validToken());
        assertThat(reply.status()).isEqualTo(500);
        assertThat(reply.json().get("code").asText()).isEqualTo("INTERNAL_ERROR");
        assertThat(reply.body()).doesNotContain("secret internal detail").doesNotContain("jdbc:");
    }

    @Test
    void generatesCorrelationIdAndEchoesItInBody() {
        Reply reply = get("/does-not-exist", KEYCLOAK.validToken());
        String header = reply.headers().firstValue("X-Correlation-Id").orElseThrow();
        assertThat(header).hasSize(36);
        assertThat(reply.json().get("correlationId").asText()).isEqualTo(header);
    }

    @Test
    void correlationIdIsPresentOnSecurityErrorsToo() {
        Reply reply = get("/auth/identity", null);
        assertThat(reply.status()).isEqualTo(401);
        String header = reply.headers().firstValue("X-Correlation-Id").orElseThrow();
        assertThat(reply.json().get("correlationId").asText()).isEqualTo(header);
    }

    @Test
    void reusesSafeClientCorrelationIdAndForwardsItToRegistry() throws Exception {
        REGISTRY.respondWith(Response.json(200, "{\"osid\":\"1-abc\"}"));
        java.net.http.HttpRequest request = java.net.http.HttpRequest
                .newBuilder(java.net.URI.create(url("/test-only/registry/1-abc")))
                .header("Authorization", "Bearer " + KEYCLOAK.validToken())
                .header("X-Correlation-Id", "client-trace-12345")
                .build();
        var response = java.net.http.HttpClient.newHttpClient()
                .send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("X-Correlation-Id")).hasValue("client-trace-12345");
        assertThat(REGISTRY.requests()).hasSize(1);
        assertThat(REGISTRY.requests().get(0).headers()).containsEntry("x-correlation-id", "client-trace-12345");
        assertThat(REGISTRY.requests().get(0).headers()).containsEntry("authorization", "Bearer test-registry-token");
    }

    @ParameterizedTest
    @CsvSource({
            "404, 404, REGISTRY_NOT_FOUND",
            "409, 409, REGISTRY_CONFLICT",
            "401, 502, REGISTRY_UNAUTHORIZED",
            "403, 502, REGISTRY_FORBIDDEN",
            "400, 502, REGISTRY_REJECTED",
            "503, 503, REGISTRY_UNAVAILABLE",
            "504, 504, REGISTRY_TIMEOUT",
            "500, 502, REGISTRY_UPSTREAM_ERROR"})
    void registryFailuresMapToApiErrors(int upstream, int expected, String code) {
        REGISTRY.respondWith(Response.json(upstream, "{\"secret\":\"upstream-payload\"}"));
        Reply reply = get("/test-only/registry/1-abc", KEYCLOAK.validToken());
        assertThat(reply.status()).isEqualTo(expected);
        assertThat(reply.json().get("code").asText()).isEqualTo(code);
        assertThat(reply.body()).doesNotContain("upstream-payload");
    }

    @Test
    void registryTimeoutIsReportedAs504() {
        REGISTRY.respondWith(Response.delayed(200, "{}", 3000));
        Reply reply = get("/test-only/registry/1-abc", KEYCLOAK.validToken());
        assertThat(reply.status()).isEqualTo(504);
        assertThat(reply.json().get("code").asText()).isEqualTo("REGISTRY_TIMEOUT");
    }
}
