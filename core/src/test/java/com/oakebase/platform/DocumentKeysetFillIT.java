package com.oakebase.platform;

import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Core plan 21e: {@link DocumentKeyset#pageKeeping} fills a page from a filter only another module
 * can answer. Run against 2 500 raw-SQL rows in a scratch table, newest first, so the chunking, the
 * scan cap and the cursor hand-over are exercised for real.
 */
@DisplayName("filter-while-paging")
class DocumentKeysetFillIT extends AbstractIntegrationTest {

    private static final String TABLE = "public.keyset_probe";
    private static final String TAG = "probe";
    private static final int ROWS = 2_500;

    @Autowired
    private JdbcTemplate jdbc;

    private final UUID org = UUID.randomUUID();
    /** All row ids, newest first. */
    private List<UUID> ids;

    @BeforeEach
    void seed() {
        jdbc.execute("DROP TABLE IF EXISTS " + TABLE);
        jdbc.execute("CREATE TABLE " + TABLE + " (id uuid PRIMARY KEY DEFAULT uuidv7(), organization_id uuid NOT NULL, "
                + "occurred_at timestamptz NOT NULL)");
        Instant newest = Instant.parse("2026-10-01T00:00:00Z");
        jdbc.update("INSERT INTO " + TABLE + " (organization_id, occurred_at) "
                + "SELECT ?, ?::timestamptz - (g * interval '1 second') FROM generate_series(0, ?) g",
                org, java.sql.Timestamp.from(newest), ROWS - 1);
        ids = jdbc.queryForList("SELECT id FROM " + TABLE + " WHERE organization_id = ? ORDER BY occurred_at DESC, id DESC",
                UUID.class, org);
        assertThat(ids).hasSize(ROWS);
    }

    @AfterEach
    void drop() {
        jdbc.execute("DROP TABLE IF EXISTS " + TABLE);
    }

    private DocumentKeyset.Filtered page(String cursor, int size, Set<UUID> wanted, AtomicInteger scans) {
        return DocumentKeyset.pageKeeping(jdbc, TABLE, org, List.of(), null, null, cursor, TAG, size, chunk -> {
            scans.incrementAndGet();
            return chunk.stream().filter(row -> wanted.contains(row.id())).toList();
        });
    }

    /** Follows the cursor to the end, returning every id kept and the number of requests it took. */
    private List<UUID> walk(int size, Set<UUID> wanted, List<Integer> pageSizes) {
        List<UUID> all = new ArrayList<>();
        String cursor = null;
        do {
            DocumentKeyset.Filtered page = page(cursor, size, wanted, new AtomicInteger());
            page.rows().forEach(row -> all.add(row.id()));
            pageSizes.add(page.rows().size());
            cursor = page.nextCursor();
            assertThat(pageSizes.size()).isLessThan(50);
        } while (cursor != null);
        return all;
    }

    @Test
    @DisplayName("matches near the top fill the page in one request, with a cursor that continues after the last returned row")
    void fillsFromTheFirstChunk() {
        Set<UUID> wanted = new HashSet<>(List.of(ids.get(3), ids.get(10), ids.get(150), ids.get(190), ids.get(199)));

        DocumentKeyset.Filtered first = page(null, 3, wanted, new AtomicInteger());
        assertThat(first.rows()).extracting(DocumentKeyset.Row::id)
                .containsExactly(ids.get(3), ids.get(10), ids.get(150));
        assertThat(first.nextCursor()).isNotNull();

        DocumentKeyset.Filtered second = page(first.nextCursor(), 3, wanted, new AtomicInteger());
        assertThat(second.rows()).extracting(DocumentKeyset.Row::id).containsExactly(ids.get(190), ids.get(199));
        assertThat(second.rows()).hasSize(2);
    }

    @Test
    @DisplayName("matches spread over many chunks are all found, in order, exactly once")
    void walksEverything() {
        Set<UUID> wanted = new HashSet<>();
        List<UUID> expected = new ArrayList<>();
        for (int i = 0; i < ROWS; i += 137) {
            wanted.add(ids.get(i));
            expected.add(ids.get(i));
        }
        List<Integer> sizes = new ArrayList<>();
        assertThat(walk(4, wanted, sizes)).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("at the scan cap a request returns a short page with a cursor, and the next request carries on")
    void scanCapReturnsAShortPageWithACursor() {
        // Matches only in the oldest 3 rows: 2 497 rows must be read first, more than one request's cap.
        Set<UUID> wanted = new HashSet<>(ids.subList(ROWS - 3, ROWS));

        DocumentKeyset.Filtered first = page(null, 10, wanted, new AtomicInteger());
        assertThat(first.rows()).isEmpty();
        assertThat(first.nextCursor()).as("not the end — the cap was hit").isNotNull();

        DocumentKeyset.Filtered second = page(first.nextCursor(), 10, wanted, new AtomicInteger());
        assertThat(second.rows()).extracting(DocumentKeyset.Row::id).containsExactlyElementsOf(ids.subList(ROWS - 3, ROWS));
        assertThat(second.nextCursor()).as("history exhausted").isNull();
    }

    @Test
    @DisplayName("nothing matching reads the history once, in chunks, and ends with no cursor")
    void nothingMatching() {
        AtomicInteger scans = new AtomicInteger();
        List<Integer> sizes = new ArrayList<>();
        String cursor = null;
        do {
            DocumentKeyset.Filtered page = page(cursor, 5, Set.of(), scans);
            assertThat(page.rows()).isEmpty();
            cursor = page.nextCursor();
            sizes.add(0);
        } while (cursor != null);
        // 2 500 rows / 200 per chunk = 13 reads (the last is partial), over two requests (cap 2 000).
        assertThat(scans.get()).isEqualTo(13);
        assertThat(sizes).hasSize(2);
    }
}
