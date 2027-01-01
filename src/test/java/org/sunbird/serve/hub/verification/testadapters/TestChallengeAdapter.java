package org.sunbird.serve.hub.verification.testadapters;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.sunbird.serve.hub.verification.api.VerificationId;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.spi.ChallengeIssued;
import org.sunbird.serve.hub.verification.spi.InitiationContext;
import org.sunbird.serve.hub.verification.spi.InitiationResult;
import org.sunbird.serve.hub.verification.spi.Unavailable;
import org.sunbird.serve.hub.verification.spi.VerificationMethodAdapter;

/**
 * Interactive test method: "delivers" a random six-digit code and exposes it to the test, as a
 * phone would to a person. Can simulate a delivery outage.
 */
public class TestChallengeAdapter implements VerificationMethodAdapter {

    public final AtomicBoolean providerDown = new AtomicBoolean();
    public final AtomicInteger initiations = new AtomicInteger();
    /** Simulated provider latency, to widen race windows. */
    public final java.util.concurrent.atomic.AtomicLong delayMillis = new java.util.concurrent.atomic.AtomicLong();
    /** When set, every request gets this code instead of a random one. */
    public final java.util.concurrent.atomic.AtomicReference<String> fixedCode =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final Map<VerificationId, String> delivered = new ConcurrentHashMap<>();

    @Override
    public VerificationMethod method() {
        return TestVerification.CHALLENGE;
    }

    @Override
    public Set<VerificationType> supportedTypes() {
        return Set.of(TestVerification.MOBILE);
    }

    @Override
    public InitiationResult initiate(InitiationContext context) {
        initiations.incrementAndGet();
        long delay = delayMillis.get();
        if (delay > 0) {
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (providerDown.get()) {
            return new Unavailable("PROVIDER_TIMEOUT");
        }
        String fixed = fixedCode.get();
        String code = fixed != null ? fixed
                : String.format("%06d", java.util.concurrent.ThreadLocalRandom.current().nextInt(1_000_000));
        delivered.put(context.id(), code);
        return new ChallengeIssued(code);
    }

    /** The code most recently delivered for a request: what the person would type in. */
    public String deliveredCode(VerificationId id) {
        return delivered.get(id);
    }
}
