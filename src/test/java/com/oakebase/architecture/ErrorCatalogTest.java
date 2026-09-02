package com.oakebase.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.oakebase.platform.api.error.ErrorCode;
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
 * Keeps the error contract coherent as the codebase grows.
 *
 * <p>Today there are a couple of dozen codes across two enums. At V1 there will be roughly 135
 * across nine. At that size two things go wrong on their own: two modules define the same code
 * with different meanings, or someone repurposes a published code for a new condition — and a
 * client branching on it breaks with nothing in any log to say why.
 *
 * <p>Discovery happens here rather than in production code on purpose. A registry living in
 * {@code platform} would have to import every module's enum, which is exactly the dependency the
 * module boundaries forbid. Test code can see the whole classpath and owes nothing to anyone.
 */
@DisplayName("error catalog")
class ErrorCatalogTest {

    private static final String ROOT = "com.oakebase";

    /** {@code MODULE.CONDITION} — upper case, one dot, underscores inside each half. */
    private static final Pattern WELL_FORMED = Pattern.compile("^[A-Z][A-Z0-9_]*\\.[A-Z][A-Z0-9_]*$");

    /** Module names that may prefix a code. "COMMON" is the cross-cutting one. */
    private static final Set<String> VALID_PREFIXES = Set.of(
            "COMMON", "INTERNAL", "PLATFORM", "IDENTITY", "ORGANIZATION", "BRANCH", "WAREHOUSE",
            "CATALOG", "PRODUCT", "PARTNER", "INVENTORY", "STOCK", "ACCOUNTING", "JOURNAL",
            "PURCHASING", "SALES");

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    /** Every {@link ErrorCode} constant declared anywhere in the codebase. */
    private static List<ErrorCode> allCodes() {
        List<ErrorCode> codes = new ArrayList<>();

        CLASSES.stream()
                .filter(c -> c.isAssignableTo(ErrorCode.class))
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
                        codes.add((ErrorCode) constant);
                    }
                });

        return codes;
    }

    @Test
    @DisplayName("no two error codes are the same")
    void codesAreGloballyUnique() {
        List<ErrorCode> codes = allCodes();
        assertThat(codes).as("no ErrorCode enums found — the discovery below is broken")
                .isNotEmpty();

        Set<String> seen = new HashSet<>();
        List<String> duplicates = codes.stream()
                .map(error -> error.code())
                .filter(code -> !seen.add(code))
                .toList();

        assertThat(duplicates)
                .as("a duplicated code means two different conditions answer to one identifier; "
                        + "a client branching on it cannot tell them apart")
                .isEmpty();
    }

    @Test
    @DisplayName("every code is MODULE.CONDITION and names a real module")
    void codesAreWellFormed() {
        for (ErrorCode code : allCodes()) {
            assertThat(code.code())
                    .as("%s is not MODULE.CONDITION", code.code())
                    .matches(WELL_FORMED);

            assertThat(code.module())
                    .as("%s uses a prefix that is not a module — add it to VALID_PREFIXES "
                            + "if a new module was introduced", code.code())
                    .isIn(VALID_PREFIXES);
        }
    }

    @Test
    @DisplayName("every code carries a description written for whoever integrates with the API")
    void codesAreDocumented() {
        for (ErrorCode code : allCodes()) {
            assertThat(code.description())
                    .as("%s has no description; it would be published to clients as a bare "
                            + "identifier with no explanation", code.code())
                    .isNotBlank()
                    .hasSizeGreaterThan(15);
        }
    }

    /**
     * Writes {@code docs/api/error-catalog.md} from the enums.
     *
     * <p>Generated rather than hand-written because a hand-written list of 135 codes is out of
     * date the first week. If the file changes, that change shows up in {@code git diff} as part
     * of the commit that changed the codes.
     */
    @Test
    @DisplayName("publishes the catalog to docs/api/error-catalog.md")
    void generatesCatalog() throws IOException {
        Map<String, List<ErrorCode>> byModule = allCodes().stream()
                .sorted(Comparator.comparing((ErrorCode error) -> error.code()))
                .collect(Collectors.groupingBy(error -> error.module(), TreeMap::new, Collectors.toList()));

        StringBuilder md = new StringBuilder("""
                # Error catalog

                Generated by `ErrorCatalogTest`. Do not edit by hand — change the enums instead.

                Every failure carries a `code`, and a client should branch on that and nothing else.
                The `message` is written for a human reading a log and may change at any time.

                ```json
                {
                  "code": "BRANCH.CODE_TAKEN",
                  "message": "branch code DHK is already used in this organization",
                  "correlationId": "01931a...",
                  "timestamp": "2026-08-27T10:15:30Z",
                  "details": [ { "field": "code", "issue": "DHK" } ]
                }
                ```

                """);

        md.append("| Codes | Modules |\n|---|---|\n| ")
                .append(allCodes().size()).append(" | ").append(byModule.size()).append(" |\n\n");

        byModule.forEach((module, codes) -> {
            md.append("## ").append(module).append("\n\n")
                    .append("| Code | Kind | Meaning |\n|---|---|---|\n");
            codes.forEach(code -> md.append("| `").append(code.code()).append("` | ")
                    .append(code.problem().name().toLowerCase(Locale.ROOT)).append(" | ")
                    .append(code.description()).append(" |\n"));
            md.append('\n');
        });

        Path out = Path.of("docs", "api", "error-catalog.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, md.toString());

        assertThat(out).exists();
    }
}
