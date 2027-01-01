package org.sunbird.serve.hub.verification.spi;

/** What {@link VerificationMethodAdapter#initiate} reports. */
public sealed interface InitiationResult permits Completed, ChallengeIssued, Pending, Unavailable {
}
