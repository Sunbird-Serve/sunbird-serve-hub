package org.sunbird.serve.hub.verification.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.sunbird.serve.hub.verification.api.EvidenceReference;
import org.sunbird.serve.hub.verification.spi.Completed;
import org.sunbird.serve.hub.verification.spi.InitiationResult;
import org.sunbird.serve.hub.verification.spi.Pending;
import org.sunbird.serve.hub.verification.spi.Unavailable;

/**
 * Last line of defence against an adapter copying the value being verified into provider data
 * that the module stores (evidence references, provider references, reason codes).
 *
 * <p>The formats of those fields already exclude free text, spaces, {@code @} and {@code +}. This
 * check additionally rejects them if they contain the assertion value (case-insensitive, for values
 * of six or more characters) or its digits when it has six or more (so a mobile number cannot
 * appear without its {@code +}). It can
 * only run at initiation, because the module does not keep the value: results from {@code poll}
 * are covered by the format rules and the adapter contract only.
 */
final class ProviderData {

    private static final int MIN_LENGTH = 6;
    private static final int MIN_DIGITS = 6;

    private ProviderData() {
    }

    static boolean echoesAssertion(InitiationResult result, String assertionValue) {
        List<String> stored = new ArrayList<>();
        if (result instanceof Completed c) {
            stored.add(c.reasonCode());
            for (EvidenceReference e : c.evidence()) {
                stored.add(e.kind());
                stored.add(e.reference());
            }
        } else if (result instanceof Pending p) {
            stored.add(p.providerReference());
        } else if (result instanceof Unavailable u) {
            stored.add(u.reasonCode());
        }
        return stored.stream().anyMatch(value -> contains(value, assertionValue));
    }

    static boolean contains(String stored, String assertionValue) {
        String haystack = stored.toLowerCase(Locale.ROOT);
        String needle = assertionValue.strip().toLowerCase(Locale.ROOT);
        // Values shorter than six characters would match unrelated identifiers by chance.
        if (needle.length() >= MIN_LENGTH && haystack.contains(needle)) {
            return true;
        }
        String digits = needle.replaceAll("[^0-9]", "");
        return digits.length() >= MIN_DIGITS && haystack.replaceAll("[^0-9]", "").contains(digits);
    }
}
