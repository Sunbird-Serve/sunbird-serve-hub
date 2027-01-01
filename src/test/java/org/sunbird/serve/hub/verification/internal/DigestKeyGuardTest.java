package org.sunbird.serve.hub.verification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import org.sunbird.serve.hub.verification.AbstractVerificationIntegrationTest;

/** Every instance and restart must use the same digest key for a key ID. Real PostgreSQL. */
class DigestKeyGuardTest extends AbstractVerificationIntegrationTest {

    @Autowired
    VerificationRepository repository;
    @Autowired
    VerificationSettings settings;
    @Autowired
    TransactionTemplate tx;

    @Test
    void startupRecordedTheConfiguredKeyAndARestartWithTheSameKeyPasses() {
        assertThat(jdbc.queryForObject("SELECT key_check FROM verification.verification_digest_key WHERE key_id = 'k1'",
                String.class)).isEqualTo(settings.digests().keyCheck());
        assertThatCode(() -> DigestKeyGuard.check(repository, tx, settings.digests())).doesNotThrowAnyException();
    }

    @Test
    void aDifferentKeyForTheSameKeyIdIsRejected() {
        Digests other = new Digests("another-key-of-at-least-32-bytes!!".getBytes(StandardCharsets.US_ASCII), "k1");

        assertThatThrownBy(() -> DigestKeyGuard.check(repository, tx, other))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("does not match the key previously used with digest-key-id 'k1'")
                .hasMessageNotContaining("another-key");
    }

    @Test
    void theStoredCheckRevealsNothingAndCannotBeChanged() {
        String stored = jdbc.queryForObject("SELECT key_check FROM verification.verification_digest_key "
                + "WHERE key_id = 'k1'", String.class);
        assertThat(stored).matches("[0-9a-f]{64}").doesNotContain("dGVzdC1vbmx5");
        assertThatThrownBy(() -> jdbc.update("UPDATE verification.verification_digest_key SET key_check = ? "
                + "WHERE key_id = 'k1'", "0".repeat(64))).isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void aNewKeyIdIsRegisteredByItsFirstUser() {
        String keyId = "t-" + UUID.randomUUID().toString().substring(0, 8);
        Digests fresh = new Digests("a-brand-new-key-of-at-least-32-byte".getBytes(StandardCharsets.US_ASCII), keyId);
        assertThatCode(() -> DigestKeyGuard.check(repository, tx, fresh)).doesNotThrowAnyException();
        assertThatCode(() -> DigestKeyGuard.check(repository, tx, fresh)).doesNotThrowAnyException();
    }
}
