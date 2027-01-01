package org.sunbird.serve.hub.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.ClientCredentialsOAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.sunbird.serve.hub.support.AbstractKeycloakIntegrationTest;

/**
 * The reference way for a calling service (Serve Volunteering) to obtain, cache and renew its
 * service token: Spring Security's OAuth2 client with the client-credentials provider. It is
 * exercised here against real Keycloak and the Hub. Not used by the Hub itself.
 */
class ClientCredentialsReferenceCallerTest extends AbstractKeycloakIntegrationTest {

    private AuthorizedClientServiceOAuth2AuthorizedClientManager manager(String clientId, String secret,
            Duration clockSkew) {
        ClientRegistration registration = ClientRegistration.withRegistrationId("serve-hub")
                .clientId(clientId)
                .clientSecret(secret)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenUri(issuer("serve-test") + "/protocol/openid-connect/token")
                .build();
        InMemoryClientRegistrationRepository registrations = new InMemoryClientRegistrationRepository(registration);
        ClientCredentialsOAuth2AuthorizedClientProvider provider = new ClientCredentialsOAuth2AuthorizedClientProvider();
        // Renew this long before expiry. Services should use about 30 to 60 seconds.
        provider.setClockSkew(clockSkew);
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(
                registrations, new InMemoryOAuth2AuthorizedClientService(registrations));
        manager.setAuthorizedClientProvider(provider);
        return manager;
    }

    private static OAuth2AccessToken token(AuthorizedClientServiceOAuth2AuthorizedClientManager manager) {
        return manager.authorize(OAuth2AuthorizeRequest.withClientRegistrationId("serve-hub")
                .principal("serve-volunteering").build()).getAccessToken();
    }

    @Test
    void tokenIsCachedUntilNearExpiryAndThenRenewed() throws Exception {
        var manager = manager("serve-volunteering-short", "test-only-short-secret", Duration.ofSeconds(1));

        OAuth2AccessToken first = token(manager);
        OAuth2AccessToken again = token(manager);
        assertThat(again.getTokenValue()).as("cached: no new token request").isEqualTo(first.getTokenValue());
        assertThat(get("/test-only/service/consumer", first.getTokenValue()).status())
                .as("authenticated; this short-lived test client is not a mapped consumer").isEqualTo(403);

        long waitMillis = Duration.between(Instant.now(), first.getExpiresAt()).toMillis();
        Thread.sleep(Math.max(0, waitMillis));
        OAuth2AccessToken renewed = token(manager);

        assertThat(renewed.getTokenValue()).as("renewed after expiry").isNotEqualTo(first.getTokenValue());
        assertThat(renewed.getExpiresAt()).isAfter(first.getExpiresAt());
        assertThat(get("/auth/identity", renewed.getTokenValue()).status()).isEqualTo(200);
    }

    @Test
    void referenceCallerReachesTheServiceOperationAsItsMappedConsumer() {
        var manager = manager("serve-volunteering", "test-only-volunteering-secret", Duration.ofSeconds(60));
        Reply reply = get("/test-only/service/consumer", token(manager).getTokenValue());
        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.json().get("consumer").asText()).isEqualTo("identity");
    }
}
