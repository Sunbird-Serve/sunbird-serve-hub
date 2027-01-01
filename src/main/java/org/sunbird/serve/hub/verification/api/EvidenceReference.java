package org.sunbird.serve.hub.verification.api;

import java.util.regex.Pattern;

/**
 * Reference to evidence supporting an outcome, held by the provider or another system, for
 * example {@code PROVIDER_TRANSACTION} and the provider's transaction ID. Verification stores only
 * the reference, never raw provider responses, documents or secrets.
 */
public record EvidenceReference(String kind, String reference) {

    private static final Pattern REFERENCE = Pattern.compile("^[\\x21-\\x7E]{1,256}$");

    public EvidenceReference {
        Codes.require(kind, Codes.CODE, "evidence kind");
        Codes.require(reference, REFERENCE, "evidence reference");
    }
}
