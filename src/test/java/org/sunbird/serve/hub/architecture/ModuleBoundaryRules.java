package org.sunbird.serve.hub.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import java.util.List;
import java.util.function.Function;
import org.springframework.data.repository.Repository;

/**
 * The Serve Hub module dependency rules, parameterised by root package so that the same rules can
 * be run against the real code and against deliberately violating fixtures.
 *
 * <pre>
 * root.organisation.api / .internal     Organisation Management
 * root.verification.api / .internal     Verification
 * root.common | security | registry | database    shared technical infrastructure
 * </pre>
 */
final class ModuleBoundaryRules {

    record NamedRule(String name, Function<String, ArchRule> rule) {
        @Override
        public String toString() {
            return name;
        }
    }

    static final List<NamedRule> ALL = List.of(
            new NamedRule("verification does not depend on organisation",
                    ModuleBoundaryRules::verificationIndependentOfOrganisation),
            new NamedRule("only verification.api is visible outside verification",
                    ModuleBoundaryRules::verificationInternalsArePrivate),
            new NamedRule("only organisation.api is visible outside organisation",
                    ModuleBoundaryRules::organisationInternalsArePrivate),
            new NamedRule("shared infrastructure does not depend on business modules",
                    ModuleBoundaryRules::sharedInfrastructureIsIndependent),
            new NamedRule("no cycles between modules and shared infrastructure",
                    ModuleBoundaryRules::noModuleCycles),
            new NamedRule("public api packages do not expose internal types",
                    ModuleBoundaryRules::apiDoesNotExposeInternals),
            new NamedRule("repositories and entities are module internal",
                    ModuleBoundaryRules::persistenceIsModuleInternal),
            new NamedRule("verification method adapters (spi) are not used outside verification",
                    ModuleBoundaryRules::verificationSpiIsNotUsedOutsideTheModule),
            new NamedRule("verification api does not depend on the adapter contract",
                    ModuleBoundaryRules::verificationApiDoesNotDependOnSpi),
            new NamedRule("verification does not depend on SERVE domain services",
                    ModuleBoundaryRules::verificationIndependentOfServeDomains));

    private ModuleBoundaryRules() {
    }

    static String[] shared(String root) {
        return new String[] {root + ".common..", root + ".security..", root + ".registry..", root + ".database.."};
    }

    /** Verification is generic and reusable, so it cannot know about Organisation Management. */
    static ArchRule verificationIndependentOfOrganisation(String root) {
        return noClasses().that().resideInAPackage(root + ".verification..")
                .should().dependOnClassesThat().resideInAPackage(root + ".organisation..")
                .because("Verification must stay independent of Organisation Management");
    }

    /**
     * Organisation Management may use Verification, but only through verification.api. This also
     * keeps every other module and shared class away from Verification repositories and tables.
     */
    static ArchRule verificationInternalsArePrivate(String root) {
        return noClasses().that().resideOutsideOfPackage(root + ".verification..")
                .should().dependOnClassesThat().resideInAPackage(root + ".verification.internal..")
                .because("modules use another module only through its public capability interfaces");
    }

    static ArchRule organisationInternalsArePrivate(String root) {
        return noClasses().that().resideOutsideOfPackage(root + ".organisation..")
                .should().dependOnClassesThat().resideInAPackage(root + ".organisation.internal..")
                .because("modules use another module only through its public capability interfaces");
    }

    static ArchRule sharedInfrastructureIsIndependent(String root) {
        return noClasses().that().resideInAnyPackage(shared(root))
                .should().dependOnClassesThat()
                .resideInAnyPackage(root + ".organisation..", root + ".verification..")
                .because("shared technical infrastructure holds no business logic and cannot depend on modules");
    }

    /**
     * Slices are organisation, verification and the shared infrastructure as a whole. Dependencies
     * inside the shared slice are not judged here.
     */
    static ArchRule noModuleCycles(String root) {
        SliceAssignment assignment = new SliceAssignment() {
            @Override
            public SliceIdentifier getIdentifierOf(JavaClass javaClass) {
                String pkg = javaClass.getPackageName();
                if (startsWithPackage(pkg, root + ".organisation")) {
                    return SliceIdentifier.of("organisation");
                }
                if (startsWithPackage(pkg, root + ".verification")) {
                    return SliceIdentifier.of("verification");
                }
                for (String shared : shared(root)) {
                    if (startsWithPackage(pkg, shared.substring(0, shared.length() - 2))) {
                        return SliceIdentifier.of("shared");
                    }
                }
                return SliceIdentifier.ignore();
            }

            @Override
            public String getDescription() {
                return "organisation, verification, shared";
            }
        };
        return slices().assignedFrom(assignment).should().beFreeOfCycles();
    }

    static ArchRule apiDoesNotExposeInternals(String root) {
        return noClasses().that().resideInAnyPackage(root + ".organisation.api..", root + ".verification.api..")
                .should().dependOnClassesThat()
                .resideInAnyPackage(root + ".organisation.internal..", root + ".verification.internal..")
                .allowEmptyShould(true)
                .because("a public capability interface must not leak private implementation types");
    }

    static ArchRule persistenceIsModuleInternal(String root) {
        return classes().that().areAssignableTo(Repository.class)
                .or().areAnnotatedWith(org.springframework.stereotype.Repository.class)
                .or().areAnnotatedWith(jakarta.persistence.Entity.class)
                .should().resideInAnyPackage(root + ".organisation.internal..", root + ".verification.internal..")
                .allowEmptyShould(true)
                .because("a module owns its tables, and repositories and entities are never public");
    }

    /**
     * Method adapters are implemented and called only inside Verification. Business modules use
     * verification.api, so they can neither implement a method nor report an outcome directly.
     */
    static ArchRule verificationSpiIsNotUsedOutsideTheModule(String root) {
        return noClasses().that().resideOutsideOfPackage(root + ".verification..")
                .should().dependOnClassesThat().resideInAPackage(root + ".verification.spi..")
                .because("outcomes are established only by Verification's own method adapters");
    }

    static ArchRule verificationApiDoesNotDependOnSpi(String root) {
        return noClasses().that().resideInAPackage(root + ".verification.api..")
                .should().dependOnClassesThat().resideInAPackage(root + ".verification.spi..")
                .allowEmptyShould(true)
                .because("consumers of the capability must not see the adapter contract");
    }

    /**
     * Verification is generic and reusable. Package names are the only signal available, so this
     * rule blocks the SERVE domains by name; code review covers the rest.
     */
    static ArchRule verificationIndependentOfServeDomains(String root) {
        return noClasses().that().resideInAPackage(root + ".verification..")
                .should().dependOnClassesThat()
                .resideInAnyPackage("..identity..", "..volunteering..", "..volunteer..", "..need..", "..fulfil..",
                        "..fulfilment..", "..agency..")
                .because("Verification must not depend on Identity, Volunteering, Need, Fulfil or Agency logic");
    }

    private static boolean startsWithPackage(String pkg, String prefix) {
        return pkg.equals(prefix) || pkg.startsWith(prefix + ".");
    }
}
