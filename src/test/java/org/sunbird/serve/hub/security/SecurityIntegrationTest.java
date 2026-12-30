package org.sunbird.serve.hub.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sunbird.serve.hub.support.AbstractIntegrationTest;
import org.sunbird.serve.hub.support.TestKeycloak;

/** Mocked integration: real security chain, JWKS served by {@link TestKeycloak}, not real Keycloak. */
class SecurityIntegrationTest extends AbstractIntegrationTest {

    private static final String IDENTITY = "/auth/identity";

    // ---- public endpoints -------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void publicEndpointsNeedNoToken(String path) {
        assertThat(get(path, null).status()).isEqualTo(200);
    }

    /** Documentation is off by default: not public, and not served even to authenticated callers. */
    @ParameterizedTest
    @ValueSource(strings = {"/v3/api-docs", "/v3/api-docs/swagger-config", "/swagger-ui.html",
            "/swagger-ui/index.html"})
    void documentationIsDisabledByDefault(String path) {
        assertThat(get(path, null).status()).isEqualTo(401);
        assertThat(get(path, KEYCLOAK.validToken()).status()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/auth/identity/", "/actuator/env/", "/actuator/info/", "/actuator/health/liveness/",
            "//auth/identity", "/auth/identity;x=1", "/auth/./identity", "/actuator/health/../env"})
    void pathVariantsNeverBypassSecurity(String path) {
        Reply anonymous = get(path, null);
        assertThat(anonymous.status()).isIn(400, 401, 403, 404);
        assertThat(anonymous.body()).doesNotContain("\"subject\"");
    }

    // ---- protected by default ---------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {IDENTITY, "/anything/else", "/users", "/actuator/info", "/actuator/env",
            "/actuator/metrics", "/actuator/heapdump", "/actuator"})
    void everythingElseRejectsAnonymousCallers(String path) {
        Reply reply = get(path, null);
        assertThat(reply.status()).isEqualTo(401);
        assertThat(reply.headers().firstValue("WWW-Authenticate")).hasValue("Bearer");
        assertThat(reply.json().get("code").asText()).isEqualTo("UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/info", "/actuator/env", "/actuator/metrics", "/actuator/heapdump",
            "/actuator/loggers", "/actuator"})
    void managementEndpointsAreDeniedEvenToAuthenticatedCallers(String path) {
        Reply reply = get(path, KEYCLOAK.validToken());
        assertThat(reply.status()).isEqualTo(403);
        assertThat(reply.json().get("code").asText()).isEqualTo("ACCESS_DENIED");
    }

    @Test
    void healthDoesNotAcceptWritesAnonymously() {
        assertThat(call("POST", "/actuator/health", null, "{}").status()).isEqualTo(401);
    }

    // ---- token rejection --------------------------------------------------------------------

    @Test
    void rejectsMissingToken() {
        assertThat(get(IDENTITY, null).status()).isEqualTo(401);
    }

    @Test
    void rejectsMalformedToken() {
        Reply reply = get(IDENTITY, "not-a-jwt");
        assertThat(reply.status()).isEqualTo(401);
        assertThat(reply.headers().firstValue("WWW-Authenticate")).hasValue("Bearer error=\"invalid_token\"");
    }

    @Test
    void rejectsExpiredToken() {
        String token = KEYCLOAK.token().expiresAt(Instant.now().minusSeconds(3600)).build();
        assertThat(get(IDENTITY, token).status()).isEqualTo(401);
    }

    @Test
    void rejectsTokenNotYetValid() {
        String token = KEYCLOAK.token().notBefore(Instant.now().plusSeconds(3600)).build();
        assertThat(get(IDENTITY, token).status()).isEqualTo(401);
    }

    @Test
    void rejectsWrongIssuer() {
        String token = KEYCLOAK.token().issuer("https://evil.example/realms/serve").build();
        assertThat(get(IDENTITY, token).status()).isEqualTo(401);
    }

    @Test
    void rejectsWrongAudience() {
        String token = KEYCLOAK.token().audience("some-other-service").build();
        assertThat(get(IDENTITY, token).status()).isEqualTo(401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ID", "Refresh", "Offline", ""})
    void rejectsTokensThatAreNotAccessTokens(String typ) {
        // Same realm, key, issuer and audience, but an ID or refresh token.
        assertThat(get(IDENTITY, KEYCLOAK.token().typ(typ).build()).status()).isEqualTo(401);
    }

    @Test
    void rejectsTokenWithoutTypClaim() {
        assertThat(get(IDENTITY, KEYCLOAK.token().typ(null).build()).status()).isEqualTo(401);
    }

    @Test
    void rejectsTokenWithoutSubject() {
        assertThat(get(IDENTITY, KEYCLOAK.token().subject(null).build()).status()).isEqualTo(401);
    }

    @Test
    void rejectsTokenSignedByUnknownKey() {
        assertThat(get(IDENTITY, KEYCLOAK.token().signedWithUnknownKey().build()).status()).isEqualTo(401);
    }

    @Test
    void rejectsUnsignedAlgNoneToken() {
        Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
        String header = enc.encodeToString("{\"alg\":\"none\"}".getBytes());
        String claims = enc.encodeToString(("{\"iss\":\"" + TestKeycloak.ISSUER + "\",\"sub\":\"x\","
                + "\"aud\":\"" + TestKeycloak.AUDIENCE + "\",\"exp\":" + (Instant.now().getEpochSecond() + 300) + "}")
                .getBytes());
        assertThat(get(IDENTITY, header + "." + claims + ".").status()).isEqualTo(401);
    }

    // ---- authenticated identity -------------------------------------------------------------

    @Test
    void acceptsValidTokenAndReturnsIssuerAndSubjectOnly() {
        Reply reply = get(IDENTITY, KEYCLOAK.token().subject("0b4f-keycloak-sub").build());
        assertThat(reply.status()).isEqualTo(200);
        JsonNode body = reply.json();
        assertThat(body.get("subject").asText()).isEqualTo("0b4f-keycloak-sub");
        assertThat(body.get("issuer").asText()).isEqualTo(TestKeycloak.ISSUER);
        // The token carried an email and username claim. Neither is exposed, nor is the token itself.
        assertThat(body.fieldNames()).toIterable().containsExactlyInAnyOrder("subject", "issuer");
        assertThat(reply.body()).doesNotContain("someone@example.org").doesNotContain("eyJ");
    }

    @Test
    void acceptsTokenWithAdditionalAudiences() {
        String token = KEYCLOAK.token().audience("account", TestKeycloak.AUDIENCE).build();
        assertThat(get(IDENTITY, token).status()).isEqualTo(200);
    }

    @Test
    void subjectAndEmailAreIndependent() {
        // Identity is (issuer, subject). Two tokens with the same email but different subjects differ.
        JsonNode a = get(IDENTITY, KEYCLOAK.token().subject("sub-a").build()).json();
        JsonNode b = get(IDENTITY, KEYCLOAK.token().subject("sub-b").build()).json();
        assertThat(List.of(a.get("subject").asText(), b.get("subject").asText())).containsExactly("sub-a", "sub-b");
    }
}
