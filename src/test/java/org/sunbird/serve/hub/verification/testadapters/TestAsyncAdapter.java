package org.sunbird.serve.hub.verification.testadapters;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.sunbird.serve.hub.verification.api.EvidenceReference;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.spi.Completed;
import org.sunbird.serve.hub.verification.spi.InitiationContext;
import org.sunbird.serve.hub.verification.spi.InitiationResult;
import org.sunbird.serve.hub.verification.spi.Pending;
import org.sunbird.serve.hub.verification.spi.PollContext;
import org.sunbird.serve.hub.verification.spi.PollResult;
import org.sunbird.serve.hub.verification.spi.Unavailable;
import org.sunbird.serve.hub.verification.spi.VerificationMethodAdapter;

/**
 * Asynchronous test method: accepts the request and finishes later. The test decides the result
 * per provider reference with {@link #finish}, or makes the provider unreachable.
 */
public class TestAsyncAdapter implements VerificationMethodAdapter {

    public final AtomicBoolean providerDown = new AtomicBoolean();
    private final Map<String, VerificationOutcome> results = new ConcurrentHashMap<>();

    @Override
    public VerificationMethod method() {
        return TestVerification.ASYNC;
    }

    @Override
    public Set<VerificationType> supportedTypes() {
        return Set.of(TestVerification.CREDENTIAL);
    }

    @Override
    public InitiationResult initiate(InitiationContext context) {
        return new Pending("job-" + context.id());
    }

    @Override
    public PollResult poll(PollContext context) {
        if (providerDown.get()) {
            return new Unavailable("PROVIDER_TIMEOUT");
        }
        VerificationOutcome outcome = results.get(context.providerReference());
        if (outcome == null) {
            return new Pending(context.providerReference());
        }
        return new Completed(outcome, "PROVIDER_DECISION",
                List.of(new EvidenceReference("PROVIDER_JOB", context.providerReference())));
    }

    public void finish(String providerReference, VerificationOutcome outcome) {
        results.put(providerReference, outcome);
    }
}
