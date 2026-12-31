package org.sunbird.archfixture.compliant.verification.internal;

import org.sunbird.archfixture.compliant.common.Util;
import org.sunbird.archfixture.compliant.registry.RegistryClientFixture;
import org.sunbird.archfixture.compliant.verification.api.VerificationApi;

public class VerificationImpl implements VerificationApi {
    Util util;
    RegistryClientFixture registry;
    VerificationRepository repository;
}
