package org.sunbird.serve.hub.verification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.sunbird.serve.hub.verification.api.VerificationException;
import org.sunbird.serve.hub.verification.api.VerificationException.Reason;
import org.sunbird.serve.hub.verification.spi.VerificationMethodAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestAsyncAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestChallengeAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestLookupAdapter;
import org.sunbird.serve.hub.verification.testadapters.TestVerification;

/** Startup validation and deterministic method selection, without Spring or a database. */
class VerificationSettingsTest {

    static final String KEY = "dGVzdC1vbmx5LXZlcmlmaWNhdGlvbi1kaWdlc3Qta2V5LTAwMDE=";

    static VerificationProperties.TypeConfig type(String type, String... methods) {
        return new VerificationProperties.TypeConfig(type, List.of(methods));
    }

    static VerificationProperties.MethodConfig method(String method) {
        return new VerificationProperties.MethodConfig(method, Duration.ofMinutes(5), 3);
    }

    static VerificationProperties.ConsumerConfig consumer(String id, String... types) {
        return new VerificationProperties.ConsumerConfig(id, List.of(types), null);
    }

    static VerificationProperties.ConsumerConfig service(String id, String client, String... types) {
        return new VerificationProperties.ConsumerConfig(id, List.of(types), client);
    }

    @Test
    void servicesMapToAtMostOneConsumer() {
        var t = List.of(type("MOBILE_OWNERSHIP", "TEST_CHALLENGE"));
        var m = List.of(method("TEST_CHALLENGE"));
        VerificationSettings s = settings(KEY, t, m, List.of(service("identity", "serve-volunteering", "MOBILE_OWNERSHIP"),
                consumer("organisation", "MOBILE_OWNERSHIP")), new TestChallengeAdapter());
        assertThat(s.consumerForService("serve-volunteering")).contains(new org.sunbird.serve.hub.verification.api
                .ConsumerId("identity"));
        assertThat(s.consumerForService("serve-need")).as("unmapped service").isEmpty();
        assertThat(s.consumerForService("organisation")).as("consumer IDs are not client IDs").isEmpty();
        assertStartupFails(() -> settings(KEY, t, m, List.of(service("identity", "serve-volunteering", "MOBILE_OWNERSHIP"),
                service("other", "serve-volunteering", "MOBILE_OWNERSHIP")), new TestChallengeAdapter()),
                "mapped to more than one consumer");
    }

    static VerificationSettings settings(String key, List<VerificationProperties.TypeConfig> types,
            List<VerificationProperties.MethodConfig> methods, List<VerificationProperties.ConsumerConfig> consumers,
            VerificationMethodAdapter... adapters) {
        return settings(key, Duration.ofSeconds(60), types, methods, consumers, adapters);
    }

    static VerificationSettings settings(String key, Duration lease, List<VerificationProperties.TypeConfig> types,
            List<VerificationProperties.MethodConfig> methods, List<VerificationProperties.ConsumerConfig> consumers,
            VerificationMethodAdapter... adapters) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        for (int i = 0; i < adapters.length; i++) {
            beans.registerSingleton("adapter" + i, adapters[i]);
        }
        return new VerificationSettings(
                new VerificationProperties("verification", key, "k1", lease, types, methods, consumers),
                beans.getBeanProvider(VerificationMethodAdapter.class));
    }

    @Test
    void initiationLeaseIsBounded() {
        assertStartupFails(() -> settings(KEY, Duration.ofSeconds(1), List.of(), List.of(), List.of()), "initiation-lease");
        assertStartupFails(() -> settings(KEY, Duration.ofHours(1), List.of(), List.of(), List.of()), "initiation-lease");
        assertThat(settings(KEY, Duration.ofSeconds(30), List.of(), List.of(), List.of()).initiationLease())
                .isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void noDefaultKeyExistsAndBlankKeysDoNotCount() {
        VerificationSettings blank = settings("   ", List.of(), List.of(), List.of());
        assertThat(blank.isConfigured()).isFalse();
        assertThatThrownBy(blank::digests).isInstanceOf(VerificationException.class);
    }

    static VerificationSettings valid() {
        return settings(KEY,
                List.of(type("MOBILE_OWNERSHIP", "TEST_CHALLENGE"), type("CREDENTIAL_AUTHENTICITY", "TEST_LOOKUP", "TEST_ASYNC")),
                List.of(method("TEST_CHALLENGE"), method("TEST_LOOKUP"), method("TEST_ASYNC")),
                List.of(consumer("alpha", "MOBILE_OWNERSHIP", "CREDENTIAL_AUTHENTICITY")),
                new TestChallengeAdapter(), new TestLookupAdapter(), new TestAsyncAdapter());
    }

    @Test
    void shippedDefaultsAreInert() {
        VerificationSettings s = settings(null, List.of(), List.of(), List.of());
        assertThat(s.isConfigured()).isFalse();
        assertThatThrownBy(s::digests).isInstanceOfSatisfying(VerificationException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.NOT_CONFIGURED));
    }

    @Test
    void selectionIsDeterministicAndRespectsConstraints() {
        VerificationSettings s = valid();
        assertThat(s.select(TestVerification.CREDENTIAL, Set.of()).method()).isEqualTo(TestVerification.LOOKUP);
        assertThat(s.select(TestVerification.CREDENTIAL, Set.of(TestVerification.ASYNC)).method())
                .isEqualTo(TestVerification.ASYNC);
        assertThat(s.select(TestVerification.CREDENTIAL, Set.of(TestVerification.ASYNC, TestVerification.LOOKUP))
                .method()).as("configured order wins").isEqualTo(TestVerification.LOOKUP);
        assertThatThrownBy(() -> s.select(TestVerification.MOBILE, Set.of(TestVerification.LOOKUP)))
                .isInstanceOfSatisfying(VerificationException.class,
                        e -> assertThat(e.reason()).isEqualTo(Reason.NO_ACCEPTABLE_METHOD));
        assertThatThrownBy(() -> s.select(TestVerification.ORGANISATION, Set.of()))
                .isInstanceOfSatisfying(VerificationException.class,
                        e -> assertThat(e.reason()).isEqualTo(Reason.UNSUPPORTED_TYPE));
    }

    @Test
    void misconfigurationFailsStartup() {
        var challenge = new TestChallengeAdapter();
        var m = List.of(method("TEST_CHALLENGE"));
        var t = List.of(type("MOBILE_OWNERSHIP", "TEST_CHALLENGE"));
        var c = List.of(consumer("alpha", "MOBILE_OWNERSHIP"));

        assertStartupFails(() -> settings(null, t, m, c, challenge), "digest-key is required");
        assertStartupFails(() -> settings("c2hvcnQta2V5", t, m, c, challenge), "at least 32 bytes");
        assertStartupFails(() -> settings("not base64!!", t, m, c, challenge), "not valid base64");
        assertStartupFails(() -> settings(KEY, t, m, c), "has no adapter");
        assertStartupFails(() -> settings(KEY, t, List.of(), c, challenge), "no entry");
        assertStartupFails(() -> settings(KEY, List.of(type("ORGANISATION_REGISTRATION", "TEST_CHALLENGE")), m,
                List.of(), challenge), "does not support type");
        assertStartupFails(() -> settings(KEY, t, m, List.of(consumer("alpha", "ORGANISATION_REGISTRATION")),
                challenge), "not configured");
        assertStartupFails(() -> settings(KEY, t, m, c, challenge, new TestChallengeAdapter()), "more than one adapter");
        assertStartupFails(() -> settings(KEY, List.of(t.get(0), t.get(0)), m, c, challenge), "more than once");
        assertStartupFails(() -> settings(KEY, t, m, List.of(c.get(0), c.get(0)), challenge), "more than once");
        assertStartupFails(() -> settings(KEY, List.of(type("mobile", "TEST_CHALLENGE")), m, List.of(), challenge),
                "invalid type");
        assertStartupFails(() -> settings(KEY, t, List.of(new VerificationProperties.MethodConfig("TEST_CHALLENGE",
                Duration.ofDays(31), 3)), c, challenge), "ttl");
    }

    private static void assertStartupFails(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String text) {
        assertThatThrownBy(call).isInstanceOf(IllegalStateException.class).hasMessageContaining(text);
    }

    @Test
    void digestKeyIsNeverPrinted() {
        var props = new VerificationProperties("verification", KEY, "k1", Duration.ofSeconds(60), List.of(), List.of(),
                List.of());
        assertThat(props.toString()).doesNotContain(KEY);
        assertThat(valid().digests().toString()).doesNotContain(KEY);
    }
}
