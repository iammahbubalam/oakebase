package com.oakebase.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * The module model is ours. This test is what makes it real.
 *
 * <p>Oakebase deliberately uses no modularity framework: modules are packages, and their boundaries
 * are the rules below. ArchUnit is a test-scope assertion library here — it checks the rules we
 * wrote, it does not define what a module is. See {@code CLAUDE.md} and spec §3.4, §5.2, §6.
 *
 * <p>If a change makes this test fail, the change is wrong. Do not relax the rule to make it pass.
 */
@DisplayName("module boundaries")
class ModuleBoundaryTest {

    private static final String ROOT = "com.oakebase";

    /**
     * Every module, in dependency order. Adding a module means adding it here and to
     * {@link #moduleDependenciesFollowTheMatrix()}.
     */
    private static final String[] MODULES = {
            "shared", "platform", "identity", "organization",
            "catalog", "partner", "inventory", "accounting",
            "purchasing", "sales"
    };

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    private static String pkg(String module) {
        return ROOT + "." + module;
    }

    // ---------------------------------------------------------------- boundaries

    @Test
    @DisplayName("a module's internals are invisible to every other module")
    void moduleInternalsAreModulePrivate() {
        for (String module : MODULES) {
            noClasses()
                    .that().resideOutsideOfPackage(pkg(module) + "..")
                    .should().dependOnClassesThat().resideInAPackage(pkg(module) + ".internal..")
                    .because(module + ".internal is module-private; go through " + module + ".api")
                    .allowEmptyShould(true)
                    .check(CLASSES);
        }
    }

    @Test
    @DisplayName("module dependencies follow the matrix in CLAUDE.md")
    void moduleDependenciesFollowTheMatrix() {
        layeredArchitecture()
                .consideringOnlyDependenciesInLayers()

                .optionalLayer("shared").definedBy(pkg("shared") + "..")
                .optionalLayer("platform").definedBy(pkg("platform") + "..")
                .optionalLayer("identity").definedBy(pkg("identity") + "..")
                .optionalLayer("organization").definedBy(pkg("organization") + "..")
                .optionalLayer("catalog").definedBy(pkg("catalog") + "..")
                .optionalLayer("partner").definedBy(pkg("partner") + "..")
                .optionalLayer("inventory").definedBy(pkg("inventory") + "..")
                .optionalLayer("accounting").definedBy(pkg("accounting") + "..")
                .optionalLayer("purchasing").definedBy(pkg("purchasing") + "..")
                .optionalLayer("sales").definedBy(pkg("sales") + "..")

                // shared depends on nothing and is available to all
                .whereLayer("shared").mayOnlyBeAccessedByLayers(
                        "platform", "identity", "organization", "catalog", "partner",
                        "inventory", "accounting", "purchasing", "sales")
                .whereLayer("platform").mayOnlyBeAccessedByLayers(
                        "identity", "organization", "catalog", "partner",
                        "inventory", "accounting", "purchasing", "sales")

                .whereLayer("organization").mayOnlyBeAccessedByLayers(
                        "identity", "inventory", "accounting", "purchasing", "sales")
                .whereLayer("identity").mayOnlyBeAccessedByLayers("purchasing", "sales")
                .whereLayer("catalog").mayOnlyBeAccessedByLayers("inventory", "purchasing", "sales")
                .whereLayer("partner").mayOnlyBeAccessedByLayers("accounting", "purchasing", "sales")
                .whereLayer("inventory").mayOnlyBeAccessedByLayers("purchasing", "sales")
                .whereLayer("accounting").mayOnlyBeAccessedByLayers("purchasing", "sales")

                // documents orchestrate; nothing orchestrates them, and they never see each other
                .whereLayer("purchasing").mayNotBeAccessedByAnyLayer()
                .whereLayer("sales").mayNotBeAccessedByAnyLayer()

                .because("dependencies flow down only — spec §5.2")
                .check(CLASSES);
    }

    @Test
    @DisplayName("no dependency cycles between modules")
    void modulesAreFreeOfCycles() {
        slices()
                .matching(ROOT + ".(*)..")
                .should().beFreeOfCycles()
                .because("a cycle means two modules are really one")
                .check(CLASSES);
    }

    @Test
    @DisplayName("shared depends on no other module")
    void sharedDependsOnNothing() {
        noClasses()
                .that().resideInAPackage(pkg("shared") + "..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        pkg("platform") + "..", pkg("identity") + "..", pkg("organization") + "..",
                        pkg("catalog") + "..", pkg("partner") + "..", pkg("inventory") + "..",
                        pkg("accounting") + "..", pkg("purchasing") + "..", pkg("sales") + "..")
                .because("shared is value types only")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    // ---------------------------------------------------------------- inside a module

    @Test
    @DisplayName("@Transactional lives only in internal.service")
    void transactionBoundaryIsInTheApplicationService() {
        String springTransactional = "org.springframework.transaction.annotation.Transactional";
        String jakartaTransactional = "jakarta.transaction.Transactional";

        noClasses()
                .that().resideOutsideOfPackage("..internal.service..")
                .should().beAnnotatedWith(springTransactional)
                .orShould().beAnnotatedWith(jakartaTransactional)
                .because("one command = one application service method = one transaction — spec §5")
                .allowEmptyShould(true)
                .check(CLASSES);

        noMethods()
                .that().areDeclaredInClassesThat().resideOutsideOfPackage("..internal.service..")
                .should().beAnnotatedWith(springTransactional)
                .orShould().beAnnotatedWith(jakartaTransactional)
                .because("controllers, repositories and aggregates do not open transactions")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    @DisplayName("domain does not depend on web or persistence")
    void domainDoesNotDependOnDelivery() {
        noClasses()
                .that().resideInAPackage("..internal.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..internal.web..", "..internal.persistence..")
                .because("aggregates hold the rules; they do not know how they are delivered or stored")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    @DisplayName("controllers do not reach past the service into persistence")
    void webGoesThroughTheService() {
        noClasses()
                .that().resideInAPackage("..internal.web..")
                .should().dependOnClassesThat().resideInAPackage("..internal.persistence..")
                .because("a controller that touches a repository has no transaction boundary")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    // ---------------------------------------------------------------- types

    @Test
    @DisplayName("money and quantity are never floating point")
    void noFloatingPointFields() {
        ArchRule rule = noFields()
                .should().haveRawType(double.class)
                .orShould().haveRawType(float.class)
                .orShould().haveRawType(Double.class)
                .orShould().haveRawType(Float.class)
                .because("money is BigDecimal — spec §7.2")
                .allowEmptyShould(true);

        rule.check(CLASSES);
    }
}
