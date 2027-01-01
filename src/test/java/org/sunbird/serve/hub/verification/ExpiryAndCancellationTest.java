package org.sunbird.serve.hub.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.MOBILE;

import org.junit.jupiter.api.Test;
import org.sunbird.serve.hub.verification.api.ResponseResult.Result;
import org.sunbird.serve.hub.verification.api.VerificationException;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationStatus;
import org.sunbird.serve.hub.verification.api.VerificationView;

/** Expiry is applied lazily, on the next operation; no scheduler is involved. */
class ExpiryAndCancellationTest extends AbstractVerificationIntegrationTest {

    private void makeOverdue(VerificationId id) {
        // Simulates the passage of time. expires_at is the only timestamp a test may move.
        jdbc.update("UPDATE verification.verification_request SET expires_at = created_at + interval '1 microsecond', "
                + "version = version + 1 WHERE id = ?", id.value());
    }

    private String challengeDigestOf(VerificationId id) {
        return jdbc.queryForObject("SELECT challenge_digest FROM verification.verification_request WHERE id = ?",
                String.class, id.value());
    }

    @Test
    void expiryIsSetFromTheMethodTtl() {
        VerificationView v = alpha.request(request(MOBILE, "+919800000100"));
        assertThat(java.time.Duration.between(v.createdAt(), v.expiresAt())).hasMinutes(10);
    }

    @Test
    void anOverdueChallengeExpiresAndRejectsTheCorrectResponse() {
        VerificationView started = alpha.request(request(MOBILE, "+919800000101"));
        makeOverdue(started.id());

        var result = alpha.respond(started.id(), challenge.deliveredCode(started.id()));

        assertThat(result.result()).isEqualTo(Result.NOT_ACCEPTING_RESPONSES);
        assertThat(result.verification().status()).isEqualTo(VerificationStatus.EXPIRED);
        assertThat(result.verification().outcome()).isEmpty();
        assertThat(challengeDigestOf(started.id())).as("challenge digest removed on expiry").isNull();
        assertThat(events(started.id())).last().isEqualTo("EXPIRED:IN_PROGRESS>EXPIRED:system");
    }

    @Test
    void readingAnOverdueRequestExpiresIt() {
        VerificationView started = alpha.request(request(MOBILE, "+919800000102"));
        makeOverdue(started.id());

        assertThat(alpha.find(started.id()).orElseThrow().status()).isEqualTo(VerificationStatus.EXPIRED);
        assertThat(alpha.cancel(started.id()).status()).as("terminal, unchanged").isEqualTo(VerificationStatus.EXPIRED);
    }

    @Test
    void cancellationIsTerminalAndIdempotent() {
        VerificationView started = alpha.request(request(MOBILE, "+919800000103"));

        VerificationView cancelled = alpha.cancel(started.id());
        assertThat(cancelled.status()).isEqualTo(VerificationStatus.CANCELLED);
        assertThat(cancelled.outcome()).isEmpty();
        assertThat(challengeDigestOf(started.id())).as("challenge digest removed on cancellation").isNull();
        assertThat(alpha.cancel(started.id()).status()).isEqualTo(VerificationStatus.CANCELLED);
        assertThat(alpha.respond(started.id(), challenge.deliveredCode(started.id())).result())
                .isEqualTo(Result.NOT_ACCEPTING_RESPONSES);
        assertThat(alpha.initiate(started.id(), "+919800000103").status()).isEqualTo(VerificationStatus.CANCELLED);
        assertThat(events(started.id())).filteredOn(e -> e.startsWith("CANCELLED")).hasSize(1);
    }

    @Test
    void initiateChecksTheAssertionValue() {
        challenge.providerDown.set(true);
        VerificationView requested = alpha.request(request(MOBILE, "+919800000104"));
        challenge.providerDown.set(false);

        assertThatThrownBy(() -> alpha.initiate(requested.id(), "+919800000999"))
                .isInstanceOfSatisfying(VerificationException.class,
                        e -> assertThat(e.reason()).isEqualTo(VerificationException.Reason.ASSERTION_MISMATCH))
                .hasMessageNotContaining("+919800000999");
        assertThat(alpha.find(requested.id()).orElseThrow().status()).isEqualTo(VerificationStatus.REQUESTED);
    }
}
