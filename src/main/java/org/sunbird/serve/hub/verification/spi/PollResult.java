package org.sunbird.serve.hub.verification.spi;

/** What {@link VerificationMethodAdapter#poll} reports. */
public sealed interface PollResult permits Completed, Pending, Unavailable {
}
