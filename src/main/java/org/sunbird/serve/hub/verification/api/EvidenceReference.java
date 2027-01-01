package org.sunbird.serve.hub.verification.api;

import java.util.regex.Pattern;

/**
 * Reference to evidence supporting an outcome, held by the provider or another system, for
 * example {@code PROVIDER_TRANSACTION} and the provider's transaction ID.
 *
 * <p>Verification stores only this reference, never raw provider responses, documents or secrets.
 * The format is deliberately narrow: an upper-case kind, and an opaque identifier of at most 128
 * letters, digits and {@code . _ : -}. Spaces, {@code @} and {@code +} are rejected, so free
 * text, email addresses and E.164 numbers cannot be stored as a reference. The database enforces
 * the same format. The module also rejects a reference that contains the assertion value being
 * verified.
 */
public record EvidenceReference(String kind, String reference) {

    public static final Pattern REFERENCE = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    public EvidenceReference {
        Codes.require(kind, Codes.CODE, "evidence kind");
        Codes.require(reference, REFERENCE, "evidence reference");
    }
}
