package org.sunbird.serve.hub.verification.spi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.testadapters.TestAsyncAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestChallengeAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestLookupAdapter;

/**
 * The adapter contract. The parameterised checks apply to every adapter; a new provider adapter is
 * added to {@link #adapters()} to be held to the same rules.
 */
class AdapterContractTest {

    static Stream<VerificationMethodAdapter> adapters() {
        return Stream.of(new TestChallengeAdapter(), new TestLookupAdapter(), new TestAsyncAdapter());
    }

    @ParameterizedTest
    @MethodSource("adapters")
    void everyAdapterDeclaresAMethodAndItsTypes(VerificationMethodAdapter adapter) {
        assertThat(adapter.method()).isNotNull();
        assertThat(adapter.supportedTypes()).isNotEmpty();
    }

    @ParameterizedTest
    @MethodSource("adapters")
    void everyAdapterReturnsAResultForEachSupportedType(VerificationMethodAdapter adapter) {
        adapter.supportedTypes().forEach(type -> {
            InitiationResult result = adapter.initiate(new InitiationContext(VerificationId.random(), type, "REG-value"));
            assertThat(result).isNotNull();
            assertThat(result.toString()).doesNotContain("REG-value");
        });
    }

    @Test
    void resultsCarryNoSecretsInToString() {
        assertThat(new ChallengeIssued("123456").toString()).doesNotContain("123456");
        assertThat(new InitiationContext(VerificationId.random(), new org.sunbird.serve.hub.verification.api
                .VerificationType("MOBILE_OWNERSHIP"), "+919800000001").toString()).doesNotContain("+919800000001");
    }

    @Test
    void resultsAreValidated() {
        assertThatThrownBy(() -> new ChallengeIssued("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Completed(VerificationOutcome.VERIFIED, "lower-case", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Completed(null, "OK", List.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Pending("has space")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Pending("job-for-someone@example.org")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Pending("+919800000001")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Unavailable("Provider said: timeout")).as("reason codes are codes, not messages")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Unavailable(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pollIsOptionalForNonAsynchronousMethods() {
        PollResult result = new TestLookupAdapter().poll(new PollContext(VerificationId.random(),
                new org.sunbird.serve.hub.verification.api.VerificationType("ORGANISATION_REGISTRATION"), "ref"));
        assertThat(result).isEqualTo(new Unavailable("POLL_NOT_SUPPORTED"));
    }
}
