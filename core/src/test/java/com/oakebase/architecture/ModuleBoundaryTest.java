package com.oakebase.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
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
            "catalog", "supplier", "customer", "inventory", "accounting",
            "purchasing", "sales"
    };

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    private static String pkg(String module) {
        return ROOT + "." + module;
    }

    // ---------------------------------------------------------------- the guard
    //
    // Every rule below carries allowEmptyShould(true), because a module package legitimately
    // holds no classes until its slice is built. That leniency has a sharp edge: a typo in a
    // package name makes a rule match nothing and pass forever, so the suite stays green while
    // enforcing nothing at all.
    //
    // This test closes that hole. It asserts MODULES and the packages on disk are the same set,
    // in both directions, so a misspelled entry or an unregistered new module fails the build.

    @Test
    @DisplayName("MODULES matches the packages that actually exist")
    void moduleListIsAccurate() {
        Set<String> declared = Set.of(MODULES);

        Set<String> onDisk = CLASSES.stream()
                .map(c -> c.getPackageName())
                .filter(p -> p.startsWith(ROOT + "."))
                .map(p -> p.substring(ROOT.length() + 1))
                .map(p -> p.contains(".") ? p.substring(0, p.indexOf('.')) : p)
                .collect(Collectors.toSet());

        assertThat(onDisk)
                .as("a module package exists that MODULES does not declare — "
                        + "register it here and in moduleDependenciesFollowTheMatrix()")
                .isSubsetOf(declared);

        assertThat(declared)
                .as("MODULES declares a package that does not exist — typo, or a module "
                        + "that was renamed. Every rule scoped to it is silently passing.")
                .isSubsetOf(onDisk);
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
                .optionalLayer("supplier").definedBy(pkg("supplier") + "..")
                .optionalLayer("customer").definedBy(pkg("customer") + "..")
                .optionalLayer("inventory").definedBy(pkg("inventory") + "..")
                .optionalLayer("accounting").definedBy(pkg("accounting") + "..")
                .optionalLayer("purchasing").definedBy(pkg("purchasing") + "..")
                .optionalLayer("sales").definedBy(pkg("sales") + "..")

                // shared depends on nothing and is available to all
                .whereLayer("shared").mayOnlyBeAccessedByLayers(
                        "platform", "identity", "organization", "catalog", "supplier", "customer",
                        "inventory", "accounting", "purchasing", "sales")
                .whereLayer("platform").mayOnlyBeAccessedByLayers(
                        "identity", "organization", "catalog", "supplier", "customer",
                        "inventory", "accounting", "purchasing", "sales")

                .whereLayer("organization").mayOnlyBeAccessedByLayers(
                        "identity", "catalog", "supplier", "customer", "inventory", "accounting",
                        "purchasing", "sales")
                // catalog, supplier and customer added post-hoc, not in the original spec matrix:
                // the matrix predates the decision (plan 05, then 06, then 07) that product/
                // category/price_list, supplier and customer are all organization-scoped. Without
                // this, nothing could validate an organizationId stamped on any of them against a
                // real, active organization — every other module that stamps one (identity's
                // RoleAssignmentService.owningOrganization) validates it through organization's
                // published api/query, and these would otherwise be the one place in the codebase
                // trusting an organization id on faith.
                // Still no cross-module FK (rule 4) — a query-time existence check only.
                // Nothing imports identity. Every module needs an authorization check, and
                // identity already depends on organization for scope assignments — so letting
                // organization import identity back would be a cycle this test would fail on.
                // The contract (AuthorizationService, CurrentUser, Permission, ScopeRef) lives in
                // platform.api.security, which everyone may depend on; identity supplies the
                // implementation at runtime. Dependency inversion, and it keeps the graph acyclic.
                .whereLayer("identity").mayNotBeAccessedByAnyLayer()
                .whereLayer("catalog").mayOnlyBeAccessedByLayers("inventory", "purchasing", "sales")
                // supplier feeds purchasing only — sales needs customer instead (plan 07), not
                // supplier; the two are siblings with no dependency on each other, matching
                // purchasing/sales' own no-cross-reference rule.
                .whereLayer("supplier").mayOnlyBeAccessedByLayers("purchasing")
                .whereLayer("customer").mayOnlyBeAccessedByLayers("sales")
                .whereLayer("inventory").mayOnlyBeAccessedByLayers("purchasing", "sales")
                // inventory posts the stock movements it owns - adjustments and in-transit write-offs - itself
                // (core plan 26); it is below purchasing and sales, and accounting depends only on organization.
                .whereLayer("accounting").mayOnlyBeAccessedByLayers("inventory", "purchasing", "sales")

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
                        pkg("catalog") + "..", pkg("supplier") + "..", pkg("customer") + "..",
                        pkg("inventory") + "..",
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

    // ---------------------------------------------------------------- errors

    @Test
    @DisplayName("DomainException is the only exception this codebase declares")
    void oneExceptionType() {
        // The rule that keeps error handling flat as modules multiply. Without it, the next
        // module writes `throw new IllegalStateException("stock too low")` — no code, no status,
        // a 500 — and within months half the failures have codes and half do not.
        //
        // A new failure is a new ErrorCode constant, never a new exception class. A subclass of
        // DomainException is allowed, but only earns its place when another module must catch it
        // to change behaviour; until someone writes that catch, it is a type nobody uses.
        classes()
                .that().areAssignableTo(Throwable.class)
                .and().resideInAPackage(ROOT + "..")
                .should().beAssignableTo(
                        com.oakebase.platform.api.error.DomainException.class)
                .because("errors are distinguished by ErrorCode, not by exception type")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    @DisplayName("only the web layer knows about HTTP")
    void httpStaysInTheWebLayer() {
        // Services are called by scheduled jobs and event handlers too, where a status code is
        // meaningless. Problem -> HttpStatus is mapped in exactly one place.
        noClasses()
                .that().resideInAnyPackage("..internal.domain..", "..internal.service..",
                        "..internal.persistence..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework.http..", "jakarta.servlet..")
                .because("HTTP is a delivery detail; the domain must not encode it")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    @DisplayName("only purchasing may reverse a receipt — StockLedger.reverseReceipt skips the reserved floor")
    void onlyPurchasingReversesAReceipt() {
        // Plan 17 fix round: reverseReceipt removes stock that never existed, so it skips the
        // reserved floor and the batch's issuable status. Any other caller using it to issue stock
        // would take a confirmed order's goods. Today only GoodsReceiptService.reverse needs it.
        noClasses()
                .that().resideOutsideOfPackages("..purchasing..", "..inventory..")
                .should().callMethod(com.oakebase.inventory.api.command.StockLedger.class,
                        "reverseReceipt",
                        com.oakebase.inventory.api.command.PostMovementCommand.class)
                .because("a receipt reversal is the only issue allowed below what is reserved")
                .allowEmptyShould(true)
                .check(CLASSES);
    }

    @Test
    @DisplayName("only sales may put stock back after a delivery reversal - StockLedger.returnToStock skips HOLD_STOCK")
    void onlySalesReturnsStockToItsLocation() {
        // Core plan 26: returnToStock re-receives stock that left this same location, so it does not ask whether the
        // location may hold stock. Any other caller could use it to bring new stock into a location that cannot hold it.
        noClasses()
                .that().resideOutsideOfPackages("..sales..", "..inventory..")
                .should().callMethod(com.oakebase.inventory.api.command.StockLedger.class,
                        "returnToStock",
                        com.oakebase.inventory.api.command.PostMovementCommand.class)
                .because("returning stock to where it left is the only arrival allowed at a location that cannot hold stock")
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
