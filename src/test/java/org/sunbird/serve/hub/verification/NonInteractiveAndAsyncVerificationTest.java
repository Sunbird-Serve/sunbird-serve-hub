package org.sunbird.serve.hub.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.ASYNC;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.CREDENTIAL;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.ORGANISATION;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.sunbird.serve.hub.verification.api.Awaiting;
import org.sunbird.serve.hub.verification.api.EvidenceReference;
import org.sunbird.serve.hub.verification.api.ResponseResult.Result;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationRequest;
import org.sunbird.serve.hub.verification.api.VerificationStatus;
import org.sunbird.serve.hub.verification.api.VerificationView;

class NonInteractiveAndAsyncVerificationTest extends AbstractVerificationIntegrationTest {

    // ---- non-interactive ------------------------------------------------------------------------

    @Test
    void nonInteractiveMethodCompletesImmediatelyWithEvidenceReference() {
        VerificationView v = alpha.request(request(ORGANISATION, "REG-12345"));

        assertThat(v.status()).isEqualTo(VerificationStatus.COMPLETED);
        assertThat(v.outcome()).contains(VerificationOutcome.VERIFIED);
        assertThat(v.outcomeReason()).contains("REGISTRY_MATCH");
        assertThat(v.evidence()).containsExactly(new EvidenceReference("PROVIDER_TRANSACTION", "txn-" + v.id()));
        assertThat(events(v.id())).containsExactly("CREATED:->REQUESTED:consumer:alpha",
                "COMPLETED:REQUESTED>COMPLETED:method:TEST_LOOKUP");
        assertThat(alpha.respond(v.id(), "anything").result()).isEqualTo(Result.NOT_ACCEPTING_RESPONSES);
    }

    @Test
    void notVerifiedAndInconclusiveAreDistinctOutcomes() {
        assertThat(alpha.request(request(ORGANISATION, "NOPE-1")).outcome()).contains(VerificationOutcome.NOT_VERIFIED);
        assertThat(alpha.request(request(ORGANISATION, "UNKNOWN-1")).outcome())
                .contains(VerificationOutcome.INCONCLUSIVE);
    }

    @Test
    void providerFailureIsNeverNotVerified() {
        lookup.unavailable.set(true);
        VerificationView timedOut = alpha.request(request(ORGANISATION, "REG-1"));
        assertThat(timedOut.status()).isEqualTo(VerificationStatus.REQUESTED);
        assertThat(timedOut.outcome()).isEmpty();

        lookup.unavailable.set(false);
        lookup.failWith.set(new IllegalStateException("provider said: secret REG-2 detail"));
        VerificationView crashed = alpha.request(request(ORGANISATION, "REG-2"));
        assertThat(crashed.status()).isEqualTo(VerificationStatus.REQUESTED);
        assertThat(crashed.outcome()).isEmpty();
        assertThat(jdbc.queryForList("SELECT reason_code FROM verification.verification_event WHERE request_id = ? "
                + "AND event_type = 'INITIATION_FAILED'", String.class, crashed.id().value()))
                .containsExactly("ADAPTER_ERROR");

        lookup.failWith.set(null);
        assertThat(alpha.initiate(crashed.id(), "REG-2").outcome()).contains(VerificationOutcome.VERIFIED);
    }

    @Test
    void adapterResultThatWouldStoreTheAssertionValueIsRefused() {
        VerificationView v = alpha.request(request(ORGANISATION, "LEAK-NGO-778899"));

        assertThat(v.status()).as("not stored, not an outcome").isEqualTo(VerificationStatus.REQUESTED);
        assertThat(v.outcome()).isEmpty();
        assertThat(jdbc.queryForList("SELECT reason_code FROM verification.verification_event WHERE request_id = ? "
                + "AND event_type = 'INITIATION_FAILED'", String.class, v.id().value()))
                .containsExactly("ADAPTER_CONTRACT_VIOLATION");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification.verification_evidence WHERE request_id = ?",
                Integer.class, v.id().value())).isZero();
        assertThat(rowAsText(v.id())).doesNotContain("778899");
    }

    // ---- asynchronous ---------------------------------------------------------------------------

    private VerificationView startAsync(String value) {
        // CREDENTIAL_AUTHENTICITY prefers TEST_LOOKUP; constraining to TEST_ASYNC selects the second method.
        return alpha.request(new VerificationRequest(subject(), CREDENTIAL, value, unique("key"), Set.of(ASYNC)));
    }

    @Test
    void asynchronousMethodCompletesLaterOnRefresh() {
        VerificationView started = startAsync("credential-1");
        assertThat(started.method()).isEqualTo(ASYNC);
        assertThat(started.status()).isEqualTo(VerificationStatus.IN_PROGRESS);
        assertThat(started.awaiting()).isEqualTo(Awaiting.PROVIDER);
        assertThat(alpha.refresh(started.id()).status()).as("still working").isEqualTo(VerificationStatus.IN_PROGRESS);

        async.finish("job-" + started.id(), VerificationOutcome.VERIFIED);
        VerificationView done = alpha.refresh(started.id());

        assertThat(done.status()).isEqualTo(VerificationStatus.COMPLETED);
        assertThat(done.outcome()).contains(VerificationOutcome.VERIFIED);
        assertThat(done.evidence()).containsExactly(new EvidenceReference("PROVIDER_JOB", "job-" + started.id()));
        assertThat(events(done.id())).last().isEqualTo("COMPLETED:IN_PROGRESS>COMPLETED:method:TEST_ASYNC");
    }

    @Test
    void asynchronousProviderOutageKeepsTheRequestInProgress() {
        VerificationView started = startAsync("credential-2");
        async.providerDown.set(true);

        VerificationView stillOpen = alpha.refresh(started.id());

        assertThat(stillOpen.status()).isEqualTo(VerificationStatus.IN_PROGRESS);
        assertThat(stillOpen.outcome()).isEmpty();
        assertThat(events(started.id())).last().isEqualTo("PROVIDER_UNAVAILABLE:IN_PROGRESS>IN_PROGRESS:method:TEST_ASYNC");

        async.providerDown.set(false);
        async.finish("job-" + started.id(), VerificationOutcome.INCONCLUSIVE);
        assertThat(alpha.refresh(started.id()).outcome()).contains(VerificationOutcome.INCONCLUSIVE);
        // Terminal: a later provider answer cannot overwrite it.
        async.finish("job-" + started.id(), VerificationOutcome.VERIFIED);
        assertThat(alpha.refresh(started.id()).outcome()).contains(VerificationOutcome.INCONCLUSIVE);
    }
}
