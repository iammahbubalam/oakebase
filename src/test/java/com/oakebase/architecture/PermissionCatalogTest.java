package com.oakebase.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.oakebase.platform.api.security.Permission;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the permission set coherent across every module.
 *
 * <p><strong>This is a security test, not a tidiness one.</strong> A grant is matched by code
 * <em>string</em> — it has to be, because a grant loaded from the database cannot import the enum
 * that declared it, and {@code identity} may not import a business module at all. So two modules
 * declaring {@code INVENTORY.ADJUST} would produce grants that satisfy each other's checks.
 * {@code GrantTest.matchesByCode} demonstrates exactly that, deliberately.
 *
 * <p>Nothing else can catch it: the compiler is happy, the modules never see each other, and the
 * runtime backstop in {@code PermissionSyncService} only fires if both modules happen to be loaded
 * together. This test is the guard.
 */
@DisplayName("permission catalog")
class PermissionCatalogTest {

    private static final String ROOT = "com.oakebase";

    /** {@code MODULE.ACTION} — upper case, exactly one dot. */
    private static final Pattern WELL_FORMED =
            Pattern.compile("^[A-Z][A-Z0-9_]*\\.[A-Z][A-Z0-9_]*$");

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    /** Every {@link Permission} constant declared anywhere in production code. */
    private static List<Permission> declared() {
        List<Permission> permissions = new ArrayList<>();
        CLASSES.stream()
                .filter(c -> c.isAssignableTo(Permission.class))
                .filter(c -> c.isEnum())
                .map(c -> {
                    try {
                        return Class.forName(c.getFullName());
                    } catch (ClassNotFoundException e) {
                        throw new IllegalStateException("could not load " + c.getFullName(), e);
                    }
                })
                .forEach(type -> {
                    for (Object constant : type.getEnumConstants()) {
                        permissions.add((Permission) constant);
                    }
                });
        return permissions;
    }

    @Test
    @DisplayName("no two modules declare the same permission code")
    void codesAreGloballyUnique() {
        List<Permission> permissions = declared();

        // Guards the guard: if discovery silently found nothing, every assertion below would pass
        // vacuously and this test would be decoration.
        assertThat(permissions)
                .as("no Permission enums found — discovery is broken, and this test proves nothing")
                .isNotEmpty();

        Set<String> seen = new HashSet<>();
        List<String> duplicates = permissions.stream()
                .map(permission -> permission.code())
                .filter(code -> !seen.add(code))
                .toList();

        assertThat(duplicates)
                .as("a duplicated code means one module's grant satisfies another module's check — "
                        + "grants are matched by string, so this is a privilege leak, not a typo")
                .isEmpty();
    }

    @Test
    @DisplayName("every code is MODULE.ACTION and its module matches the package that declares it")
    void codesAreWellFormed() {
        for (Permission permission : declared()) {
            assertThat(permission.code())
                    .as("%s is not MODULE.ACTION", permission.code())
                    .matches(WELL_FORMED);

            // A code prefixed with another module's name would sit in that module's section of the
            // catalog and read as that module's capability. Cheap to prevent, confusing to inherit.
            String owningPackage = permission.getClass().getName();
            assertThat(owningPackage)
                    .as("%s is declared in %s but claims module %s",
                            permission.code(), owningPackage, permission.module())
                    .contains("." + permission.module().toLowerCase(Locale.ROOT) + ".");
        }
    }

    @Test
    @DisplayName("every permission carries a description an administrator could act on")
    void codesAreDocumented() {
        for (Permission permission : declared()) {
            assertThat(permission.description())
                    .as("%s has no usable description; it would appear in the role editor as a "
                            + "bare identifier", permission.code())
                    .isNotBlank()
                    .hasSizeGreaterThan(20);
        }
    }

    /**
     * Publishes {@code docs/api/permission-catalog.md}, the list an administrator picks from and
     * the frontend branches on. Generated for the same reason the error catalog is: a hand-written
     * list of permissions is wrong within a week.
     */
    @Test
    @DisplayName("publishes the catalog to docs/api/permission-catalog.md")
    void generatesCatalog() throws IOException {
        Map<String, List<Permission>> byModule = declared().stream()
                .sorted(Comparator.comparing(permission -> permission.code()))
                .collect(Collectors.groupingBy(permission -> permission.module(), TreeMap::new, Collectors.toList()));

        StringBuilder md = new StringBuilder("""
                # Permission catalog

                Generated by `PermissionCatalogTest`. Do not edit by hand — change the enums instead.

                A permission is a capability, never a job title. A role is a named set of these, and
                every check also carries a scope: holding `INVENTORY.ADJUST` means nothing until it
                is held *somewhere*.

                Codes are part of the API contract. Once published, a code never changes meaning.

                """);

        md.append("| Permissions | Modules |\n|---|---|\n| ")
                .append(declared().size()).append(" | ").append(byModule.size()).append(" |\n\n");

        byModule.forEach((module, permissions) -> {
            md.append("## ").append(module).append("\n\n| Code | Allows |\n|---|---|\n");
            permissions.forEach(p -> md.append("| `").append(p.code()).append("` | ")
                    .append(p.description()).append(" |\n"));
            md.append('\n');
        });

        Path out = Path.of("docs", "api", "permission-catalog.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, md.toString());

        assertThat(out).exists();
    }
}
