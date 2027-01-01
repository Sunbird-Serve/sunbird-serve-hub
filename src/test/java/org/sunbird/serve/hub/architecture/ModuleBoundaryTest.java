package org.sunbird.serve.hub.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.sunbird.serve.hub.architecture.ModuleBoundaryRules.NamedRule;

/** Enforces the module boundaries on the real Serve Hub code. Runs in every build and in CI. */
class ModuleBoundaryTest {

    static final String ROOT = "org.sunbird.serve.hub";
    static JavaClasses hub;

    @BeforeAll
    static void importClasses() {
        hub = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages(ROOT);
    }

    static Stream<NamedRule> rules() {
        return ModuleBoundaryRules.ALL.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rules")
    void hubRespectsModuleBoundaries(NamedRule rule) {
        rule.rule().apply(ROOT).check(hub);
    }

    /** Guards against rules that pass only because nothing was imported. */
    @Test
    void importedClassesCoverEveryModuleAndSharedPackage() {
        for (String pkg : new String[] {"organisation.internal", "verification.api", "verification.spi",
                "verification.internal", "common", "security", "registry", "database"}) {
            assertThat(hub.stream().anyMatch(c -> c.getPackageName().equals(ROOT + "." + pkg)))
                    .as("classes imported from %s.%s", ROOT, pkg).isTrue();
        }
        assertThat(hub.stream().noneMatch(c -> c.getPackageName().startsWith("org.sunbird.archfixture")))
                .as("fixtures must not be part of the analysed code").isTrue();
    }

    @Test
    void organisationAndVerificationAreTopLevelModulePackages() {
        assertThat(hub.getPackage(ROOT + ".organisation")).isNotNull();
        assertThat(hub.getPackage(ROOT + ".verification")).isNotNull();
    }
}
