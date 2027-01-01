package org.sunbird.serve.hub.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.MOBILE;

import org.junit.jupiter.api.Test;
import org.sunbird.serve.hub.verification.api.Awaiting;
import org.sunbird.serve.hub.verification.api.ResponseResult.Result;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationStatus;
import org.sunbird.serve.hub.verification.api.VerificationView;

/** Interactive verification: challenge, response, attempt limit, expiry, outage and retry. */
class InteractiveVerificationTest extends AbstractVerificationIntegrationTest {

    @Test
    void challengeIsIssuedAndCorrectResponseVerifiesTheExactAssertion() {
        VerificationView started = alpha.request(request(MOBILE, "+919800000001"));
        assertThat(started.status()).isEqualTo(VerificationStatus.IN_PROGRESS);
        assertThat(started.awaiting()).isEqualTo(Awaiting.RESPONSE);
        assertThat(started.attemptsRemaining()).contains(3);
        assertThat(started.outcome()).isEmpty();

        var result = alpha.respond(started.id(), challenge.deliveredCode(started.id()));

        assertThat(result.result()).isEqualTo(Result.ACCEPTED);
        VerificationView done = result.verification();
        assertThat(done.status()).isEqualTo(VerificationStatus.COMPLETED);
        assertThat(done.outcome()).contains(VerificationOutcome.VERIFIED);
        assertThat(done.outcomeReason()).contains("CHALLENGE_PASSED");
        assertThat(done.method()).isEqualTo(started.method());
        assertThat(done.completedAt()).isPresent();
        assertThat(done.awaiting()).isEqualTo(Awaiting.NOTHING);
        assertThat(alpha.isVerified(done.id(), "+919800000001")).isTrue();
        assertThat(alpha.isVerified(done.id(), "+919800000002")).as("different value").isFalse();
        // The consumer reads when, how and with what result this exact value was verified.
        VerificationView forValue = alpha.findForAssertion(done.id(), "+919800000001").orElseThrow();
        assertThat(forValue.outcome()).contains(VerificationOutcome.VERIFIED);
        assertThat(forValue.completedAt()).contains(done.completedAt().orElseThrow());
        assertThat(forValue.method()).isEqualTo(started.method());
        assertThat(alpha.findForAssertion(done.id(), "+919800000002")).as("other value").isEmpty();
        assertThat(beta.findForAssertion(done.id(), "+919800000001")).as("other consumer").isEmpty();
        assertThat(events(done.id())).containsExactly(
                "CREATED:->REQUESTED:consumer:alpha",
                "INITIATED:REQUESTED>IN_PROGRESS:consumer:alpha",
                "COMPLETED:IN_PROGRESS>COMPLETED:consumer:alpha");
    }

    @Test
    void wrongResponsesAreCountedAndExhaustionGivesNotVerified() {
        VerificationView started = alpha.request(request(MOBILE, "+919800000010"));

        var first = alpha.respond(started.id(), "wrong-1");
        assertThat(first.result()).isEqualTo(Result.INCORRECT);
        assertThat(first.verification().attemptsRemaining()).contains(2);
        assertThat(alpha.respond(started.id(), "wrong-2").result()).isEqualTo(Result.INCORRECT);
        var last = alpha.respond(started.id(), "wrong-3");

        assertThat(last.result()).isEqualTo(Result.ATTEMPTS_EXHAUSTED);
        assertThat(last.verification().outcome()).contains(VerificationOutcome.NOT_VERIFIED);
        assertThat(last.verification().outcomeReason()).contains("ATTEMPTS_EXHAUSTED");
        // The correct code no longer helps, and the outcome is unchanged.
        var late = alpha.respond(started.id(), challenge.deliveredCode(started.id()));
        assertThat(late.result()).isEqualTo(Result.NOT_ACCEPTING_RESPONSES);
        assertThat(late.verification().outcome()).contains(VerificationOutcome.NOT_VERIFIED);
        assertThat(alpha.isVerified(started.id(), "+919800000010")).isFalse();
    }

    @Test
    void duplicateCorrectSubmissionDoesNotChangeTheOutcome() {
        VerificationView started = alpha.request(request(MOBILE, "+919800000020"));
        String code = challenge.deliveredCode(started.id());
        assertThat(alpha.respond(started.id(), code).result()).isEqualTo(Result.ACCEPTED);

        var again = alpha.respond(started.id(), code);

        assertThat(again.result()).isEqualTo(Result.NOT_ACCEPTING_RESPONSES);
        assertThat(again.verification().outcome()).contains(VerificationOutcome.VERIFIED);
        assertThat(events(started.id())).filteredOn(e -> e.startsWith("COMPLETED")).hasSize(1);
    }

    @Test
    void deliveryOutageLeavesTheRequestRequestedAndRetryWorks() {
        challenge.providerDown.set(true);
        VerificationView requested = alpha.request(request(MOBILE, "+919800000030"));
        assertThat(requested.status()).isEqualTo(VerificationStatus.REQUESTED);
        assertThat(requested.awaiting()).isEqualTo(Awaiting.INITIATION);
        assertThat(requested.outcome()).as("an outage is never NOT_VERIFIED").isEmpty();
        assertThat(alpha.respond(requested.id(), "123456").result()).isEqualTo(Result.NOT_ACCEPTING_RESPONSES);

        challenge.providerDown.set(false);
        VerificationView retried = alpha.initiate(requested.id(), "+919800000030");

        assertThat(retried.status()).isEqualTo(VerificationStatus.IN_PROGRESS);
        assertThat(alpha.respond(retried.id(), challenge.deliveredCode(retried.id())).result())
                .isEqualTo(Result.ACCEPTED);
        assertThat(events(requested.id())).containsExactly(
                "CREATED:->REQUESTED:consumer:alpha",
                "INITIATION_FAILED:REQUESTED>REQUESTED:method:TEST_CHALLENGE",
                "INITIATED:REQUESTED>IN_PROGRESS:consumer:alpha",
                "COMPLETED:IN_PROGRESS>COMPLETED:consumer:alpha");
    }
}
