package org.sunbird.serve.hub.verification.internal;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.sunbird.serve.hub.verification.api.VerificationStatus;

/**
 * The permitted status transitions. The database trigger {@code verification_request_guard}
 * enforces the same rules independently.
 */
final class Lifecycle {

    private static final Map<VerificationStatus, Set<VerificationStatus>> NEXT = Map.of(
            VerificationStatus.REQUESTED, EnumSet.of(VerificationStatus.REQUESTED, VerificationStatus.IN_PROGRESS,
                    VerificationStatus.COMPLETED, VerificationStatus.EXPIRED, VerificationStatus.CANCELLED),
            VerificationStatus.IN_PROGRESS, EnumSet.of(VerificationStatus.IN_PROGRESS, VerificationStatus.COMPLETED,
                    VerificationStatus.EXPIRED, VerificationStatus.CANCELLED),
            VerificationStatus.COMPLETED, EnumSet.noneOf(VerificationStatus.class),
            VerificationStatus.EXPIRED, EnumSet.noneOf(VerificationStatus.class),
            VerificationStatus.CANCELLED, EnumSet.noneOf(VerificationStatus.class));

    private Lifecycle() {
    }

    /** Staying in REQUESTED or IN_PROGRESS is allowed (for example a failed attempt); terminal rows never change. */
    static boolean allowed(VerificationStatus from, VerificationStatus to) {
        return NEXT.get(from).contains(to);
    }

    static void require(VerificationStatus from, VerificationStatus to) {
        if (!allowed(from, to)) {
            throw new IllegalStateException("Illegal verification transition " + from + " -> " + to);
        }
    }
}
