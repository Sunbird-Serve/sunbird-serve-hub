package org.sunbird.serve.hub.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * Stand-in for Keycloak in mocked integration tests. Serves a JWKS document over HTTP and signs
 * tokens with the matching key. This is NOT Keycloak: see the live tests for the real thing.
 */
public final class TestKeycloak implements AutoCloseable {

    public static final String ISSUER = "https://keycloak.test/realms/serve";
    public static final String AUDIENCE = "serve-hub";

    private final RSAKey signingKey;
    private final RSAKey foreignKey;
    private final FakeHttpServer jwksServer;

    public TestKeycloak() {
        try {
            signingKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
            foreignKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        String jwks = new JWKSet(signingKey.toPublicJWK()).toString();
        jwksServer = new FakeHttpServer().respondWith(FakeHttpServer.Response.json(200, jwks));
    }

    public String jwkSetUri() {
        return jwksServer.url() + "/certs";
    }

    public TokenBuilder token() {
        return new TokenBuilder();
    }

    /** A valid token for subject "kc-subject-1". Modify through the builder to make it invalid. */
    public String validToken() {
        return token().build();
    }

    @Override
    public void close() {
        jwksServer.close();
    }

    public final class TokenBuilder {
        private String issuer = ISSUER;
        private List<String> audience = List.of(AUDIENCE);
        private String subject = "kc-subject-1";
        private Instant expiresAt = Instant.now().plusSeconds(300);
        private Instant notBefore = null;
        private boolean signWithForeignKey = false;
        private String email = "someone@example.org";
        private String typ = "Bearer";

        public TokenBuilder issuer(String v) { issuer = v; return this; }
        public TokenBuilder audience(String... v) { audience = List.of(v); return this; }
        public TokenBuilder subject(String v) { subject = v; return this; }
        public TokenBuilder expiresAt(Instant v) { expiresAt = v; return this; }
        public TokenBuilder notBefore(Instant v) { notBefore = v; return this; }
        public TokenBuilder signedWithUnknownKey() { signWithForeignKey = true; return this; }
        public TokenBuilder typ(String v) { typ = v; return this; }

        public String build() {
            JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                    .issuer(issuer)
                    .audience(audience)
                    .issueTime(new Date())
                    .expirationTime(Date.from(expiresAt))
                    .claim("typ", typ)
                    .claim("email", email)
                    .claim("preferred_username", "someone");
            if (subject != null) {
                claims.subject(subject);
            }
            if (notBefore != null) {
                claims.notBeforeTime(Date.from(notBefore));
            }
            try {
                RSAKey key = signWithForeignKey ? foreignKey : signingKey;
                SignedJWT jwt = new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                        claims.build());
                jwt.sign(new RSASSASigner(key));
                return jwt.serialize();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
