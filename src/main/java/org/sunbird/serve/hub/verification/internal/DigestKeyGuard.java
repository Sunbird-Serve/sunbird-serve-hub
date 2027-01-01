package org.sunbird.serve.hub.verification.internal;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.sunbird.serve.hub.database.ModuleMigrations;

/**
 * Fails startup if this instance's digest key differs from the key already recorded for the same
 * key ID. Without this check, an instance started with a different key would silently stop matching
 * existing assertion and challenge digests, and several instances could disagree.
 *
 * <p>The first instance to start with a key ID records its check value (an HMAC of a fixed label,
 * not the key). Every later instance and restart must produce the same value. Runs after the
 * module migrations, which it depends on.
 */
@Component
class DigestKeyGuard implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(DigestKeyGuard.class);

    private final VerificationSettings settings;
    private final VerificationRepository repository;
    private final TransactionTemplate tx;

    DigestKeyGuard(VerificationSettings settings, VerificationRepository repository, TransactionTemplate tx,
            ModuleMigrations migrationsMustRunFirst) {
        this.settings = settings;
        this.repository = repository;
        this.tx = tx;
    }

    @Override
    public void afterPropertiesSet() {
        if (settings.isConfigured()) {
            check(repository, tx, settings.digests());
        }
    }

    static void check(VerificationRepository repository, TransactionTemplate tx, Digests digests) {
        String expected = digests.keyCheck();
        String stored = tx.execute(status -> repository.registerKeyCheck(digests.keyId(), expected,
                Instant.now().truncatedTo(ChronoUnit.MICROS)));
        if (!Digests.same(expected, stored)) {
            throw new IllegalStateException("Invalid verification configuration: serve.hub.verification.digest-key does "
                    + "not match the key previously used with digest-key-id '" + digests.keyId() + "'. All instances "
                    + "must use the same key; a different key needs a new key ID and a planned rotation");
        }
        log.info("Verification digest key '{}' confirmed", digests.keyId());
    }
}
