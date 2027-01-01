package org.sunbird.archfixture.compliant.verification.internal;

import java.util.List;
import org.sunbird.archfixture.compliant.common.Util;
import org.sunbird.archfixture.compliant.registry.RegistryClientFixture;
import org.sunbird.archfixture.compliant.verification.api.VerificationApi;
import org.sunbird.archfixture.compliant.verification.spi.MethodAdapter;

/** Allowed: the module's internals use its own adapter contract and shared infrastructure. */
public class VerificationImpl implements VerificationApi {
    Util util;
    RegistryClientFixture registry;
    VerificationRepository repository;
    List<MethodAdapter> adapters;
}
