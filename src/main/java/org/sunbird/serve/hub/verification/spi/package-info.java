/**
 * Method adapter contract of the Verification module: how a verification method (OTP challenge,
 * registry lookup, cryptographic check) is plugged in and replaced.
 *
 * <p>Implementations are Spring beans inside the Verification module, or in future provider
 * packages of it. Business modules must not implement or call adapters: they use
 * {@code verification.api} only, which the architecture tests enforce. An adapter performs the
 * method and reports what happened; it never decides the lifecycle status, and it is never given
 * the subject reference or the consumer identity.
 */
package org.sunbird.serve.hub.verification.spi;
