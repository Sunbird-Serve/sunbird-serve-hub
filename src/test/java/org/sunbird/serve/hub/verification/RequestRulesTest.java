package org.sunbird.serve.hub.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.ASYNC;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.CHALLENGE;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.CREDENTIAL;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.LOOKUP;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.MOBILE;
import static org.sunbird.serve.hub.verification.testadapters.TestVerification.ORGANISATION;

import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.sunbird.serve.hub.verification.api.ConsumerId;
import org.sunbird.serve.hub.verification.api.SubjectRef;
import org.sunbird.serve.hub.verification.api.VerificationException.Reason;
import org.sunbird.serve.hub.verification.api.VerificationException;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationRequest;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.api.VerificationView;

/** Consumer scoping, type permissions, method selection and idempotency. */
class RequestRulesTest extends AbstractVerificationIntegrationTest {

    private static void rejected(ThrowingCallable call, Reason reason) {
        assertThatThrownBy(call).isInstanceOfSatisfying(VerificationException.class,
                e -> assertThat(e.reason()).isEqualTo(reason));
    }

    // ---- consumer identity and authorisation ----------------------------------------------------

    @Test
    void unregisteredConsumerIsRejected() {
        rejected(() -> verification.forConsumer(new ConsumerId("organisation")), Reason.CONSUMER_NOT_REGISTERED);
    }

    @Test
    void consumerMayOnlyRequestPermittedTypes() {
        rejected(() -> beta.request(request(ORGANISATION, "REG-1")), Reason.TYPE_NOT_PERMITTED);
    }

    @Test
    void anotherConsumersRequestIsInvisibleAndCannotBeChanged() {
        VerificationView mine = alpha.request(request(MOBILE, "+919800000200"));
        String code = challenge.deliveredCode(mine.id());

        assertThat(beta.find(mine.id())).isEmpty();
        rejected(() -> beta.respond(mine.id(), code), Reason.NOT_FOUND);
        rejected(() -> beta.cancel(mine.id()), Reason.NOT_FOUND);
        rejected(() -> beta.refresh(mine.id()), Reason.NOT_FOUND);
        rejected(() -> beta.initiate(mine.id(), "+919800000200"), Reason.NOT_FOUND);
        assertThat(beta.isVerified(mine.id(), "+919800000200")).isFalse();
        // Knowing the request ID and subject is not authorisation: alpha's request is untouched.
        assertThat(alpha.find(mine.id()).orElseThrow().status()).isEqualTo(mine.status());
        assertThat(events(mine.id())).hasSize(2);
    }

    // ---- type and method selection --------------------------------------------------------------

    @Test
    void unsupportedTypeIsRejectedExplicitly() {
        rejected(() -> alpha.request(request(new VerificationType("INDIVIDUAL_IDENTITY"), "x")), Reason.UNSUPPORTED_TYPE);
    }

    @Test
    void firstConfiguredMethodIsSelectedWithoutConstraints() {
        assertThat(alpha.request(request(CREDENTIAL, "REG-c1")).method()).isEqualTo(LOOKUP);
    }

    @Test
    void constraintsSelectAnAcceptableMethodAndNeverFallBack() {
        assertThat(alpha.request(new VerificationRequest(subject(), CREDENTIAL, "c2", unique("k"), Set.of(ASYNC)))
                .method()).isEqualTo(ASYNC);
        rejected(() -> alpha.request(new VerificationRequest(subject(), MOBILE, "+919800000201", unique("k"),
                Set.of(LOOKUP))), Reason.NO_ACCEPTABLE_METHOD);
        rejected(() -> alpha.request(new VerificationRequest(subject(), ORGANISATION, "REG-1", unique("k"),
                Set.of(new VerificationMethod("SOMETHING_STRONGER")))), Reason.NO_ACCEPTABLE_METHOD);
    }

    @Test
    void providerOutageDoesNotSwitchToAnotherMethod() {
        lookup.unavailable.set(true);
        VerificationView v = alpha.request(request(CREDENTIAL, "REG-c3"));
        assertThat(v.method()).isEqualTo(LOOKUP);
        assertThat(v.status().name()).isEqualTo("REQUESTED");
    }

    // ---- idempotency ----------------------------------------------------------------------------

    @Test
    void repeatedRequestReturnsTheSameRequestWithoutInitiatingAgain() {
        VerificationRequest req = request(MOBILE, "+919800000202");
        VerificationView first = alpha.request(req);
        int initiations = challenge.initiations.get();

        VerificationView second = alpha.request(req);

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(challenge.initiations.get()).isEqualTo(initiations);
        assertThat(events(first.id())).hasSize(2);
    }

    @Test
    void sameKeyWithDifferentParametersIsAConflict() {
        VerificationRequest req = request(MOBILE, "+919800000203");
        alpha.request(req);
        rejected(() -> alpha.request(new VerificationRequest(req.subject(), MOBILE, "+919800000204",
                req.idempotencyKey())), Reason.IDEMPOTENCY_CONFLICT);
        rejected(() -> alpha.request(new VerificationRequest(new SubjectRef("registration", unique("other")), MOBILE,
                "+919800000203", req.idempotencyKey())), Reason.IDEMPOTENCY_CONFLICT);
        rejected(() -> alpha.request(new VerificationRequest(req.subject(), MOBILE, "+919800000203",
                req.idempotencyKey(), Set.of(CHALLENGE))), Reason.IDEMPOTENCY_CONFLICT);
    }

    @Test
    void idempotencyIsScopedToTheConsumer() {
        VerificationRequest req = request(MOBILE, "+919800000205");
        VerificationView a = alpha.request(req);
        VerificationView b = beta.request(req);
        assertThat(b.id()).isNotEqualTo(a.id());
    }
}
