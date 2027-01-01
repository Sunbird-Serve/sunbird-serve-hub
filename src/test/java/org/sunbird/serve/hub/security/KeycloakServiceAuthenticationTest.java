package org.sunbird.serve.hub.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.sunbird.serve.hub.support.AbstractKeycloakIntegrationTest;
import org.sunbird.serve.hub.verification.api.ConsumerId;
import org.sunbird.serve.hub.verification.api.SubjectRef;
import org.sunbird.serve.hub.verification.api.VerificationCapability;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationRequest;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.api.VerificationView;

/**
 * Service-to-service authentication against a real Keycloak. The service-only operation under test
 * is the Verification consumer resolution ({@code /test-only/service/...}, test sources only).
 */
class KeycloakServiceAuthenticationTest extends AbstractKeycloakIntegrationTest {

    static final String VOLUNTEERING = "test-only-volunteering-secret";
    static final String CONSUMER = "/test-only/service/consumer";

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    VerificationCapability verification;

    private static String volunteering() {
        return serviceToken("serve-volunteering", VOLUNTEERING);
    }

    // ---- token claim structure issued by Keycloak -------------------------------------------

    @Test
    void keycloakServiceTokenHasTheClaimsTheHubReliesOn() {
        JsonNode c = claims(volunteering());
        assertThat(c.get("typ").asText()).isEqualTo("Bearer");
        assertThat(c.get("azp").asText()).isEqualTo("serve-volunteering");
        assertThat(c.get("client_id").asText()).isEqualTo("serve-volunteering");
        assertThat(c.get("preferred_username").asText()).isEqualTo("service-account-serve-volunteering");
        assertThat(c.has("sid")).as("no login session").isFalse();
        assertThat(c.has("session_state")).isFalse();
        assertThat(c.get("iss").asText()).isEqualTo(issuer("serve-test"));
        assertThat(c.get("aud").toString()).as("audience resolved from the Hub client role").contains(HUB_CLIENT);
        assertThat(c.at("/resource_access/serve-hub/roles").toString()).contains("verification-consumer");
    }

    @Test
    void keycloakUserTokenHasNoServiceAccountClaims() {
        JsonNode c = claims(userToken());
        assertThat(c.has("client_id")).isFalse();
        assertThat(c.has("sid")).as("a person's login session").isTrue();
        assertThat(c.get("azp").asText()).isEqualTo("serve-ui-test");
        assertThat(c.get("preferred_username").asText()).isEqualTo("test.user");
        assertThat(c.at("/resource_access/serve-hub/roles").toString())
                .as("the test user was deliberately given the Hub role").contains("verification-consumer");
    }

    @Test
    void theDocumentedReferenceConfigurationProducesAValidHubServiceToken() {
        // docs/keycloak/serve-hub-service-clients.example.json, imported unchanged as realm "serve-reference".
        String secret = generatedSecret("serve-reference", "serve-volunteering");
        JsonNode c = claims(serviceToken("serve-reference", "serve-volunteering", secret));
        assertThat(c.get("typ").asText()).isEqualTo("Bearer");
        assertThat(c.get("client_id").asText()).isEqualTo("serve-volunteering");
        assertThat(c.get("preferred_username").asText()).isEqualTo("service-account-serve-volunteering");
        assertThat(c.has("sid")).isFalse();
        assertThat(c.get("aud").toString()).contains(HUB_CLIENT);
        assertThat(c.at("/resource_access/serve-hub/roles").toString()).contains("verification-consumer");
        assertThat(c.get("exp").asLong() - c.get("iat").asLong()).isEqualTo(300);
    }

    // ---- accepted -----------------------------------------------------------------------------

    @Test
    void validServiceTokenWithThePermissionIsAccepted() {
        Reply reply = get(CONSUMER, volunteering());
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.json().get("consumer").asText()).isEqualTo("identity");
    }

    @Test
    void authenticatedServiceCanUseVerificationAsItsMappedConsumer() {
        String body = "{\"subjectId\":\"reg-" + UUID.randomUUID() + "\",\"value\":\"+919800000900\","
                + "\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\"}";
        Reply reply = call("POST", "/test-only/service/verifications", volunteering(), body, Map.of());
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.json().get("status").asText()).isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForObject("SELECT consumer_id FROM verification.verification_request WHERE id = ?::uuid",
                String.class, reply.json().get("id").asText())).isEqualTo("identity");
    }

    @Test
    void logicalConsumerIsIndependentOfTheHostingServiceAndIsolatedFromOtherConsumers() {
        // serve-volunteering authenticates; "identity" is the logical consumer it is mapped to.
        String body = "{\"subjectId\":\"reg-" + UUID.randomUUID() + "\",\"value\":\"+919800000903\","
                + "\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\"}";
        String viaService = call("POST", "/test-only/service/verifications", volunteering(), body, Map.of())
                .json().get("id").asText();
        VerificationId serviceRequest = VerificationId.parse(viaService);

        // Relocation: the same logical consumer used in-process (no service client) sees its history.
        assertThat(verification.forConsumer(new ConsumerId("identity")).find(serviceRequest)).isPresent();
        // Other consumers cannot see it.
        assertThat(verification.forConsumer(new ConsumerId("alpha")).find(serviceRequest)).isEmpty();
        assertThat(verification.forConsumer(new ConsumerId("beta")).find(serviceRequest)).isEmpty();

        // And the service cannot see another consumer's request.
        VerificationView alphaRequest = verification.forConsumer(new ConsumerId("alpha")).request(
                new VerificationRequest(new SubjectRef("registration", "reg-" + UUID.randomUUID()),
                        new VerificationType("MOBILE_OWNERSHIP"), "+919800000904", "k-" + UUID.randomUUID()));
        assertThat(get("/test-only/service/verifications/" + viaService, volunteering()).status()).isEqualTo(200);
        Reply other = get("/test-only/service/verifications/" + alphaRequest.id(), volunteering());
        assertThat(other.status()).isEqualTo(404);
        assertThat(other.json().get("code").asText()).isEqualTo("NOT_FOUND");
    }

    // ---- rejected: authentication (401) ----------------------------------------------------

    @Test
    void missingTokenIsRejected() {
        assertThat(get(CONSUMER, null).status()).isEqualTo(401);
    }

    @Test
    void invalidTokensAreRejected() {
        String token = volunteering();
        String[] parts = token.split("\\.");
        char last = parts[2].charAt(parts[2].length() - 2);
        String tampered = parts[0] + "." + parts[1] + "." + parts[2].substring(0, parts[2].length() - 2)
                + (last == 'A' ? 'B' : 'A') + parts[2].charAt(parts[2].length() - 1);
        assertThat(get(CONSUMER, tampered).status()).as("bad signature").isEqualTo(401);
        assertThat(get(CONSUMER, "not-a-token").status()).isEqualTo(401);
        // A forged payload with a valid signature from elsewhere: swap in another token's claims.
        String other = serviceToken("serve-reporting", "test-only-reporting-secret").split("\\.")[1];
        assertThat(get(CONSUMER, parts[0] + "." + other + "." + parts[2]).status()).isEqualTo(401);
    }

    @Test
    void expiredServiceTokenIsRejected() throws Exception {
        String shortLived = serviceToken("serve-volunteering-short", "test-only-short-secret");
        long exp = claims(shortLived).get("exp").asLong();
        assertThat(get(CONSUMER, shortLived).status()).as("fresh token is valid for authentication")
                .isIn(200, 403);
        long waitMillis = (exp + 2) * 1000 - System.currentTimeMillis();
        if (waitMillis > 0) {
            Thread.sleep(waitMillis);
        }
        assertThat(get(CONSUMER, shortLived).status()).isEqualTo(401);
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() {
        String foreign = serviceToken("serve-other", "serve-volunteering", "test-only-other-volunteering-secret");
        assertThat(claims(foreign).at("/resource_access/serve-hub/roles").toString()).contains("verification-consumer");
        assertThat(get(CONSUMER, foreign).status()).isEqualTo(401);
    }

    @Test
    void serviceTokenWithoutTheHubAudienceIsRejected() {
        String token = serviceToken("serve-reporting", "test-only-reporting-secret");
        assertThat(claims(token).path("aud").toString()).doesNotContain(HUB_CLIENT);
        assertThat(get(CONSUMER, token).status()).isEqualTo(401);
    }

    // ---- rejected: authorisation (403) -----------------------------------------------------

    @Test
    void serviceWithoutThePermissionIsForbidden() {
        // serve-need: valid, Hub audience, even a powerful realm role, but no Hub client role.
        String token = serviceToken("serve-need", "test-only-need-secret");
        assertThat(claims(token).get("aud").toString()).contains(HUB_CLIENT);
        Reply reply = get(CONSUMER, token);
        assertThat(reply.status()).isEqualTo(403);
        assertThat(reply.json().get("code").asText()).isEqualTo("ACCESS_DENIED");
    }

    @Test
    void permittedServiceThatIsNotAMappedConsumerIsForbidden() {
        Reply reply = get(CONSUMER, serviceToken("serve-fulfill", "test-only-fulfill-secret"));
        assertThat(reply.status()).isEqualTo(403);
        assertThat(reply.json().get("code").asText()).isEqualTo("CONSUMER_NOT_REGISTERED");
    }

    @Test
    void userTokensFromMisconfiguredClientsThatForgeServiceClaimsAreForbidden() {
        // serve-ui-forged-client-id adds client_id = azp; serve-ui-forged-everything also sets
        // preferred_username to a service-account name. Both use hardcoded-claim mappers.
        for (String client : new String[] {"serve-ui-forged-client-id", "serve-ui-forged-everything"}) {
            String token = userToken(client);
            JsonNode c = claims(token);
            assertThat(c.get("client_id").asText()).isEqualTo(client);
            assertThat(c.get("azp").asText()).isEqualTo(client);
            assertThat(c.has("sid")).as("Keycloak always adds the login session").isTrue();
            Reply reply = get(CONSUMER, token);
            assertThat(reply.status()).as(client).isEqualTo(403);
            assertThat(reply.json().get("code").asText()).as("rejected as a User, not as an unmapped service")
                    .isEqualTo("ACCESS_DENIED");
        }
        assertThat(claims(userToken("serve-ui-forged-everything")).get("preferred_username").asText())
                .isEqualTo("service-account-serve-ui-forged-everything");
    }

    @Test
    void userTokenCannotPerformAServiceOnlyOperationEvenWithTheRole() {
        Reply reply = get(CONSUMER, userToken());
        assertThat(reply.status()).isEqualTo(403);
        assertThat(reply.json().get("code").asText()).isEqualTo("ACCESS_DENIED");
        assertThat(call("POST", "/test-only/service/verifications", userToken(),
                "{\"subjectId\":\"r1\",\"value\":\"+919800000901\",\"idempotencyKey\":\"k1\"}", Map.of()).status())
                .isEqualTo(403);
    }

    // ---- consumer identity cannot be supplied by the caller ---------------------------------

    @Test
    void callerSuppliedConsumerIdentityIsIgnored() {
        Reply reply = call("GET", CONSUMER + "?consumer=beta", volunteering(), null,
                Map.of("X-Verification-Consumer", "beta"));
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.json().get("consumer").asText()).isEqualTo("identity");

        String body = "{\"subjectId\":\"reg-" + UUID.randomUUID() + "\",\"value\":\"+919800000902\","
                + "\"idempotencyKey\":\"k-" + UUID.randomUUID() + "\",\"consumer\":\"beta\"}";
        Reply created = call("POST", "/test-only/service/verifications", volunteering(), body,
                Map.of("X-Verification-Consumer", "beta"));
        assertThat(jdbc.queryForObject("SELECT consumer_id FROM verification.verification_request WHERE id = ?::uuid",
                String.class, created.json().get("id").asText())).isEqualTo("identity");
    }

    @Test
    void unauthorisedServiceCannotBorrowAConsumerIdentity() {
        Reply reply = call("GET", CONSUMER + "?consumer=identity", serviceToken("serve-fulfill", "test-only-fulfill-secret"),
                null, Map.of("X-Verification-Consumer", "identity"));
        assertThat(reply.status()).isEqualTo(403);
    }

    // ---- existing User authentication is unchanged ------------------------------------------

    @Test
    void userAuthenticationBehavesAsBefore() {
        String token = userToken();
        Reply reply = get("/auth/identity", token);
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.json().get("subject").asText()).isEqualTo(claims(token).get("sub").asText());
        assertThat(reply.json().get("issuer").asText()).isEqualTo(issuer("serve-test"));
        assertThat(reply.body()).doesNotContain("test.user@example.org");
        assertThat(get("/auth/identity", null).status()).isEqualTo(401);
        assertThat(get("/actuator/health", null).status()).isEqualTo(200);
    }
}
