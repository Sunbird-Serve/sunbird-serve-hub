package org.sunbird.serve.hub.verification.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Validation and redaction of the public value types. */
class PublicContractTest {

    @Test
    void subjectsAreOpaqueNamespacedAndSupportNonCanonicalSubjects() {
        assertThatCode(() -> new SubjectRef("registration", "reg-2026-0001")).doesNotThrowAnyException();
        assertThatCode(() -> new SubjectRef("agency-application", "app:77")).doesNotThrowAnyException();
        assertThat(new SubjectRef("registration", "reg-1").toString()).doesNotContain("reg-1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"someone@example.org", "+91 98000 00001", "a/b", "", "x y"})
    void subjectIdsRejectContactValuesAndUnsafeCharacters(String id) {
        assertThatThrownBy(() -> new SubjectRef("registration", id)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(id.isEmpty() ? "\u0000" : id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Registration", "1reg", "reg/ns", ""})
    void namespacesAreLowerCaseIdentifiers(String ns) {
        assertThatThrownBy(() -> new SubjectRef(ns, "x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void typesAndMethodsAreUpperCaseCodes() {
        assertThatCode(() -> new VerificationType("MOBILE_OWNERSHIP")).doesNotThrowAnyException();
        assertThatThrownBy(() -> new VerificationType("mobile")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VerificationMethod("SMS OTP")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConsumerId("Organisation")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requestRedactsTheAssertionAndRequiresAnIdempotencyKey() {
        var request = new VerificationRequest(new SubjectRef("registration", "r1"), new VerificationType("EMAIL_OWNERSHIP"),
                "someone@example.org", "key-1");
        assertThat(request.toString()).doesNotContain("someone@example.org").doesNotContain("r1");
        assertThatThrownBy(() -> new VerificationRequest(request.subject(), request.type(), "v", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VerificationRequest(request.subject(), request.type(), " ", "k"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VerificationRequest(request.subject(), request.type(), "x".repeat(513), "k"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void statusAndOutcomeAreSeparate() {
        assertThat(Arrays.stream(VerificationStatus.values()).filter(VerificationStatus::isTerminal))
                .containsExactly(VerificationStatus.COMPLETED, VerificationStatus.EXPIRED, VerificationStatus.CANCELLED);
        assertThat(VerificationOutcome.values()).containsExactly(VerificationOutcome.VERIFIED,
                VerificationOutcome.NOT_VERIFIED, VerificationOutcome.INCONCLUSIVE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"someone@example.org", "+919800000001", "provider said no", "{\"raw\":1}", "a/b"})
    void evidenceReferencesCannotHoldContactValuesOrFreeText(String reference) {
        assertThatThrownBy(() -> new EvidenceReference("PROVIDER_TRANSACTION", reference))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining(reference);
        assertThatThrownBy(() -> new EvidenceReference("PROVIDER_TRANSACTION", "x".repeat(129)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> new EvidenceReference("PROVIDER_TRANSACTION", "txn:2026.01-abc_9"))
                .doesNotThrowAnyException();
    }

    @Test
    void exceptionMessagesAreFixed() {
        for (VerificationException.Reason reason : VerificationException.Reason.values()) {
            assertThat(new VerificationException(reason).getMessage()).isNotBlank();
        }
    }
}
