package org.sunbird.archfixture.violating.verification.api;

import org.sunbird.archfixture.violating.verification.spi.MethodAdapter;

/** Violation: the public capability exposes the adapter contract. */
public interface SpiLeakingApi {
    MethodAdapter adapter();
}
