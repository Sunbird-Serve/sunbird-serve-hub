package org.sunbird.serve.hub.verification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.sunbird.serve.hub.verification.api.VerificationStatus.CANCELLED;
import static org.sunbird.serve.hub.verification.api.VerificationStatus.COMPLETED;
import static org.sunbird.serve.hub.verification.api.VerificationStatus.EXPIRED;
import static org.sunbird.serve.hub.verification.api.VerificationStatus.IN_PROGRESS;
import static org.sunbird.serve.hub.verification.api.VerificationStatus.REQUESTED;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationStatus;

class LifecycleAndDigestsTest {

    @ParameterizedTest(name = "{0} -> {1}: {2}")
    @CsvSource({
            "REQUESTED, IN_PROGRESS, true", "REQUESTED, COMPLETED, true", "REQUESTED, EXPIRED, true",
            "REQUESTED, CANCELLED, true", "IN_PROGRESS, COMPLETED, true", "IN_PROGRESS, EXPIRED, true",
            "IN_PROGRESS, CANCELLED, true", "IN_PROGRESS, REQUESTED, false",
            "COMPLETED, COMPLETED, false", "COMPLETED, IN_PROGRESS, false", "COMPLETED, CANCELLED, false",
            "EXPIRED, COMPLETED, false", "CANCELLED, COMPLETED, false", "EXPIRED, REQUESTED, false"})
    void transitions(VerificationStatus from, VerificationStatus to, boolean allowed) {
        assertThat(Lifecycle.allowed(from, to)).isEqualTo(allowed);
    }

    private static RequestRecord fresh() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return RequestRecord.created(UUID.randomUUID(), "alpha", "k", "f".repeat(64), "registration", "r1",
                "MOBILE_OWNERSHIP", "a".repeat(64), "k1", "TEST_CHALLENGE", null, now, now.plusSeconds(600));
    }

    @Test
    void terminalRecordsRefuseEveryChange() {
        Instant later = Instant.parse("2026-01-01T00:01:00Z");
        RequestRecord done = fresh().challengeIssued("c".repeat(64), 3, later)
                .completed(VerificationOutcome.VERIFIED, "CHALLENGE_PASSED", later);
        assertThat(done.status()).isEqualTo(COMPLETED);
        assertThat(done.challengeDigest()).isNull();
        assertThatThrownBy(() -> done.completed(VerificationOutcome.NOT_VERIFIED, "X", later))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> done.cancelled(later)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> done.expired(later)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> fresh().cancelled(later).failedAttempt(later)).isInstanceOf(IllegalStateException.class);
        assertThat(fresh().expired(later).status()).isEqualTo(EXPIRED);
        assertThat(fresh().cancelled(later).status()).isEqualTo(CANCELLED);
    }

    @Test
    void expiryIsInclusiveOfTheExpiryInstantAndIgnoresTerminalRecords() {
        RequestRecord r = fresh();
        assertThat(r.isExpiredAt(r.expiresAt().minusNanos(1000))).isFalse();
        assertThat(r.isExpiredAt(r.expiresAt())).isTrue();
        assertThat(r.cancelled(r.createdAt()).isExpiredAt(r.expiresAt().plusSeconds(1))).isFalse();
        assertThat(r.status()).isEqualTo(REQUESTED);
        assertThat(r.challengeIssued("c".repeat(64), 3, r.createdAt()).status()).isEqualTo(IN_PROGRESS);
    }

    private static final Digests DIGESTS = new Digests("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII), "k1");

    @Test
    void digestsAreKeyedStableAndDomainSeparated() {
        String a = DIGESTS.assertion("MOBILE_OWNERSHIP", "+919800000001");
        assertThat(a).matches("[0-9a-f]{64}").isEqualTo(DIGESTS.assertion("MOBILE_OWNERSHIP", "+919800000001"));
        assertThat(a).isNotEqualTo(DIGESTS.assertion("EMAIL_OWNERSHIP", "+919800000001"));
        assertThat(a).isNotEqualTo(DIGESTS.assertion("MOBILE_OWNERSHIP", "+919800000002"));
        Digests otherKey = new Digests("fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.US_ASCII), "k2");
        assertThat(a).as("keyed").isNotEqualTo(otherKey.assertion("MOBILE_OWNERSHIP", "+919800000001"));
        // Length prefixes: moving a boundary between parts changes the digest.
        assertThat(DIGESTS.fingerprint("AB", "C", "x", "d", "")).isNotEqualTo(DIGESTS.fingerprint("A", "BC", "x", "d", ""));
        UUID id = UUID.randomUUID();
        assertThat(DIGESTS.challenge(id, "123456")).isNotEqualTo(DIGESTS.challenge(UUID.randomUUID(), "123456"));
        assertThat(Digests.same(a, a)).isTrue();
        assertThat(Digests.same(a, null)).isFalse();
    }

    @Test
    void shortKeysAreRejected() {
        assertThatThrownBy(() -> new Digests(new byte[31], "k1")).isInstanceOf(IllegalArgumentException.class);
    }
}
