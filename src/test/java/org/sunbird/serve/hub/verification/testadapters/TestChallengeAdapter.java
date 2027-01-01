package org.sunbird.serve.hub.verification.testadapters;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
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
 * phone would to a person. Can simulate a delivery outage, latency, and (through
 * {@link #beforeIssue}) a provider call that blocks until the test releases it.
 */
public class TestChallengeAdapter implements VerificationMethodAdapter {

    public final AtomicBoolean providerDown = new AtomicBoolean();
    public final AtomicInteger initiations = new AtomicInteger();
    /** Simulated provider latency, to widen race windows. */
    public final AtomicLong delayMillis = new AtomicLong();
    /** When set, every request gets this code instead of a random one. */
    public final AtomicReference<String> fixedCode = new AtomicReference<>();
    /**
     * When set, called with the running call number before a code is issued. It may block, to hold
     * the provider call open, and returns the code to deliver (or {@code null} for the default).
     */
    public final AtomicReference<IntFunction<String>> beforeIssue = new AtomicReference<>();
    private final Map<VerificationId, String> delivered = new ConcurrentHashMap<>();
    private final Map<VerificationId, List<String>> history = new ConcurrentHashMap<>();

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
        int call = initiations.incrementAndGet();
        long delay = delayMillis.get();
        if (delay > 0) {
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        IntFunction<String> hook = beforeIssue.get();
        String hooked = hook == null ? null : hook.apply(call);
        if (providerDown.get()) {
            return new Unavailable("PROVIDER_TIMEOUT");
        }
        String fixed = fixedCode.get();
        String code = hooked != null ? hooked : fixed != null ? fixed
                : String.format("%06d", java.util.concurrent.ThreadLocalRandom.current().nextInt(1_000_000));
        delivered.put(context.id(), code);
        history.computeIfAbsent(context.id(), k -> new CopyOnWriteArrayList<>()).add(code);
        return new ChallengeIssued(code);
    }

    /** The code most recently delivered for a request: what the person would type in. */
    public String deliveredCode(VerificationId id) {
        return delivered.get(id);
    }

    /** Every code delivered for a request, in delivery order. */
    public List<String> deliveredCodes(VerificationId id) {
        return List.copyOf(history.getOrDefault(id, List.of()));
    }
}
