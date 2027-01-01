package org.sunbird.serve.hub.verification.testadapters;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.sunbird.serve.hub.verification.api.EvidenceReference;
import org.sunbird.serve.hub.verification.api.VerificationMethod;
import org.sunbird.serve.hub.verification.api.VerificationOutcome;
import org.sunbird.serve.hub.verification.api.VerificationType;
import org.sunbird.serve.hub.verification.spi.Completed;
import org.sunbird.serve.hub.verification.spi.InitiationContext;
import org.sunbird.serve.hub.verification.spi.InitiationResult;
import org.sunbird.serve.hub.verification.spi.Unavailable;
import org.sunbird.serve.hub.verification.spi.VerificationMethodAdapter;

/**
 * Non-interactive test method, like a registry lookup: completes on initiation. Values starting
 * with "REG-" are found, "UNKNOWN-" is inconclusive, anything else is not found.
 */
public class TestLookupAdapter implements VerificationMethodAdapter {

    /** When set, the adapter behaves like an unreachable or failing provider. */
    public final AtomicReference<RuntimeException> failWith = new AtomicReference<>();
    public final AtomicReference<Boolean> unavailable = new AtomicReference<>(false);

    @Override
    public VerificationMethod method() {
        return TestVerification.LOOKUP;
    }

    @Override
    public Set<VerificationType> supportedTypes() {
        return Set.of(TestVerification.ORGANISATION, TestVerification.CREDENTIAL);
    }

    @Override
    public InitiationResult initiate(InitiationContext context) {
        RuntimeException failure = failWith.get();
        if (failure != null) {
            throw failure;
        }
        if (unavailable.get()) {
            return new Unavailable("PROVIDER_TIMEOUT");
        }
        String value = context.assertionValue();
        if (value.startsWith("REG-")) {
            return new Completed(VerificationOutcome.VERIFIED, "REGISTRY_MATCH",
                    List.of(new EvidenceReference("PROVIDER_TRANSACTION", "txn-" + context.id())));
        }
        if (value.startsWith("LEAK-")) {
            // A faulty adapter that copies the value being verified into stored provider data.
            return new Completed(VerificationOutcome.VERIFIED, "REGISTRY_MATCH",
                    List.of(new EvidenceReference("PROVIDER_RECORD", "record-" + value)));
        }
        if (value.startsWith("UNKNOWN-")) {
            return new Completed(VerificationOutcome.INCONCLUSIVE, "REGISTRY_AMBIGUOUS", List.of());
        }
        return new Completed(VerificationOutcome.NOT_VERIFIED, "REGISTRY_NO_MATCH", List.of());
    }
}
