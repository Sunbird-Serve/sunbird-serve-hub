package org.sunbird.serve.hub.verification.api;

/** What a verification request is waiting for. Derived from its status and method progress. */
public enum Awaiting {
    /** {@code REQUESTED}: initiation must be retried ({@code initiate}). */
    INITIATION,
    /** Interactive: a challenge was issued and a response is expected ({@code respond}). */
    RESPONSE,
    /** Asynchronous: the provider completes later ({@code refresh}). */
    PROVIDER,
    /** Terminal. */
    NOTHING
}
