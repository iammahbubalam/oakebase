package com.oakebase.platform;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Launch declared (core plan 33, 2026-10-17): an applied migration is frozen. This test holds the SHA-256 of every
 * migration that existed on that day ({@code migration-baseline.sha256}) and fails the build if one is edited or removed.
 *
 * <p>A change to the schema is a <em>new</em> file with the next number. New files are free: this test only guards
 * the baseline. Never "fix" this test by regenerating the baseline - that is exactly the edit it exists to stop.
 * See {@code docs/core/MIGRATIONS.md}.
 */
@DisplayName("applied migrations are frozen")
class MigrationFreezeTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    @Test
    @DisplayName("every baseline migration still exists and is byte-for-byte unchanged")
    void baselineIsUntouched() throws Exception {
        Map<String, String> baseline = readBaseline();
        assertThat(baseline).as("the baseline must list the migrations that were applied at launch").isNotEmpty();

        for (Map.Entry<String, String> entry : baseline.entrySet()) {
            Path file = MIGRATIONS.resolve(entry.getKey());
            assertThat(file)
                    .as("%s was applied at launch and may not be removed or renamed. Add a new Vn file instead.",
                            entry.getKey())
                    .exists();
            assertThat(sha256(file))
                    .as("%s was applied at launch and may not be edited (that changes its Flyway checksum and breaks "
                                    + "every deployed database). Put the change in a NEW migration with the next number.",
                            entry.getKey())
                    .isEqualTo(entry.getValue());
        }
    }

    @Test
    @DisplayName("a migration added after launch is allowed and numbered after the baseline")
    void newMigrationsComeAfterTheBaseline() throws IOException {
        Map<String, String> baseline = readBaseline();
        int highest = baseline.keySet().stream().mapToInt(MigrationFreezeTest::versionOf).max().orElseThrow();

        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            List<String> added = files.map(p -> p.getFileName().toString())
                    .filter(name -> name.matches("V\\d+__.*\\.sql"))
                    .filter(name -> !baseline.containsKey(name))
                    .toList();
            for (String name : added) {
                assertThat(versionOf(name))
                        .as("%s is new, so its version must be higher than every launched migration (%d); "
                                + "Flyway would refuse an out-of-order version", name, highest)
                        .isGreaterThan(highest);
            }
        }
    }

    private static int versionOf(String name) {
        return Integer.parseInt(name.substring(1, name.indexOf("__")));
    }

    private static Map<String, String> readBaseline() throws IOException {
        Map<String, String> baseline = new TreeMap<>();
        try (InputStream in = MigrationFreezeTest.class.getResourceAsStream("/migration-baseline.sha256")) {
            assertThat(in).as("migration-baseline.sha256 on the test classpath").isNotNull();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.isBlank()) {
                    continue;
                }
                String[] parts = line.trim().split("\\s+");
                baseline.put(parts[0], parts[1]);
            }
        }
        return baseline;
    }

    private static String sha256(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
}
