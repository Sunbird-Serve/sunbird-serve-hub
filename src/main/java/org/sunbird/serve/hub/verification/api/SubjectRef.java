package org.sunbird.serve.hub.verification.api;

import java.util.regex.Pattern;

/**
 * Opaque, namespaced reference to what a verification is about. Verification never interprets it.
 *
 * <p>The namespace is chosen by the consumer, for example {@code registration} or
 * {@code agency-application}, so that subjects without a canonical registry record can be
 * referenced. The ID is the consumer's own identifier within that namespace. It must not be a
 * personal value such as an email address or mobile number: those are the assertion being
 * verified, not the subject.
 */
public record SubjectRef(String namespace, String id) {

    private static final Pattern NAMESPACE = Pattern.compile("^[a-z][a-z0-9_.-]{0,63}$");
    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    public SubjectRef {
        Codes.require(namespace, NAMESPACE, "subject namespace");
        Codes.require(id, ID, "subject id");
    }

    @Override
    public String toString() {
        return "SubjectRef[namespace=" + namespace + ", id=<redacted>]";
    }
}
