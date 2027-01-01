package org.sunbird.serve.hub.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.sunbird.serve.hub.architecture.ModuleBoundaryRules.NamedRule;

/**
 * Proves the rules are not vacuous. The same rules are run against two fixture code bases in
 * {@code org.sunbird.archfixture}: one that breaks every rule and one that follows them,
 * including the permitted Organisation to Verification dependency through verification.api.
 */
class ModuleBoundaryRulesDetectViolationsTest {

    static final String VIOLATING = "org.sunbird.archfixture.violating";
    static final String COMPLIANT = "org.sunbird.archfixture.compliant";
    static JavaClasses violating;
    static JavaClasses compliant;

    @BeforeAll
    static void importFixtures() {
        violating = new ClassFileImporter().importPackages(VIOLATING);
        compliant = new ClassFileImporter().importPackages(COMPLIANT);
    }

    static Stream<NamedRule> rules() {
        return ModuleBoundaryRules.ALL.stream();
    }

    @ParameterizedTest(name = "detects violation: {0}")
    @MethodSource("rules")
    void everyRuleFailsOnViolatingCode(NamedRule rule) {
        assertThatThrownBy(() -> rule.rule().apply(VIOLATING).check(violating))
                .isInstanceOf(AssertionError.class);
    }

    @ParameterizedTest(name = "accepts compliant code: {0}")
    @MethodSource("rules")
    void everyRulePassesOnCompliantCode(NamedRule rule) {
        assertThatCode(() -> rule.rule().apply(COMPLIANT).check(compliant)).doesNotThrowAnyException();
    }

    @Test
    void verificationDependingOnOrganisationIsReportedWithTheOffendingClass() {
        assertThatThrownBy(() -> ModuleBoundaryRules.verificationIndependentOfOrganisation(VIOLATING)
                .check(violating))
                .hasMessageContaining("VerificationImpl")
                .hasMessageContaining("OrganisationApi");
    }

    @Test
    void reachingIntoAnotherModulesRepositoryIsReported() {
        assertThatThrownBy(() -> ModuleBoundaryRules.verificationInternalsArePrivate(VIOLATING).check(violating))
                .hasMessageContaining("OrganisationImpl")
                .hasMessageContaining("VerificationRepository");
    }

    @Test
    void sharedInfrastructureDependingOnAModuleIsReported() {
        assertThatThrownBy(() -> ModuleBoundaryRules.sharedInfrastructureIsIndependent(VIOLATING).check(violating))
                .hasMessageContaining("RegistryUsesOrganisation");
    }

    @Test
    void cycleBetweenModulesIsReported() {
        assertThatThrownBy(() -> ModuleBoundaryRules.noModuleCycles(VIOLATING).check(violating))
                .hasMessageContaining("organisation")
                .hasMessageContaining("verification");
    }

    @Test
    void businessModuleImplementingAVerificationMethodIsReported() {
        assertThatThrownBy(() -> ModuleBoundaryRules.verificationSpiIsNotUsedOutsideTheModule(VIOLATING)
                .check(violating))
                .hasMessageContaining("OrganisationMethodAdapter");
    }

    @Test
    void verificationDependingOnIdentityIsReported() {
        assertThatThrownBy(() -> ModuleBoundaryRules.verificationIndependentOfServeDomains(VIOLATING).check(violating))
                .hasMessageContaining("IdentityDirectory");
    }

    @Test
    void organisationUsingVerificationApiIsPermitted() {
        assertThat(compliant.stream().anyMatch(c -> c.getName().endsWith("compliant.organisation.internal.OrganisationImpl")
                && c.getDirectDependenciesFromSelf().stream()
                        .anyMatch(d -> d.getTargetClass().getName().endsWith("verification.api.VerificationApi"))))
                .as("fixture really contains the permitted dependency").isTrue();
        assertThatCode(() -> ModuleBoundaryRules.ALL.forEach(r -> r.rule().apply(COMPLIANT).check(compliant)))
                .doesNotThrowAnyException();
    }
}
