package com.oakebase.accounting;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Core plan 18e-3: the journal can be listed — newest first, filtered by source document type, by
 * account (entries with a line on it), by location and by time, each line naming its account. Entries
 * are seeded with raw SQL (two lines inserted in one statement, as the balance trigger requires),
 * so the list is read against rows the posting code did not write.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("journal entry list")
class JournalEntryListIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String bearer;
    private UUID organization;
    private UUID period;
    private UUID location;
    private UUID bank;
    private UUID cash;
    private UUID revenue;
    private UUID invoiceEntry;
    private UUID manualEntry;
    private UUID locationEntry;
    private UUID receiptEntry;
    private final Instant base = Instant.parse("2026-08-01T10:00:00Z");

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        organization = TestIdentities.organization(jdbc, "JRN");
        location = TestIdentities.locationOf(jdbc, "STORE", organization, "HQ", "HQ", null, false);
        UUID year = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        period = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, year);
        bank = account("1120", "Bank", "ASSET", "DEBIT");
        cash = account("1110", "Cash in Hand", "ASSET", "DEBIT");
        revenue = account("4100", "Sales Revenue", "INCOME", "CREDIT");

        invoiceEntry = post("SALES_INVOICE", null, bank, revenue, 0);
        manualEntry = post("MANUAL", null, cash, revenue, 1);
        locationEntry = post("MANUAL", location, bank, cash, 2);
        receiptEntry = post("RECEIPT", null, cash, bank, 3);
    }

    private UUID account(String code, String name, String type, String normal) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, name, type, normal);
    }

    /** A balanced two-line entry, {@code hours} after {@link #base}: debit {@code dr}, credit {@code cr}. */
    private UUID post(String docType, UUID lineLocation, UUID dr, UUID cr, int hours) {
        // The location is a stamp on each line (core plan 25), not on the entry.
        return jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type, source_doc_id)
                    VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit, location_id)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, ?::uuid
                    FROM e, (VALUES (1, ?::uuid, 100::numeric, 0::numeric), (2, ?::uuid, 0::numeric, 100::numeric))
                        AS x(line_no, account_id, debit, credit)
                    RETURNING 1
                )
                SELECT id FROM e
                """, UUID.class, unique("JE"), organization, period,
                Timestamp.from(base.plusSeconds(hours * 3600L)), docType,
                "MANUAL".equals(docType) ? null : UUID.randomUUID(), lineLocation, dr, cr);
    }

    private JsonNode list(String bearerToken, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/journal-entries").header(HttpHeaders.AUTHORIZATION, bearerToken);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    /** Every entry id across every page at {@code limit=2}, in the order served. */
    private List<String> walk(String... filters) throws Exception {
        List<String> ids = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            List<String> params = new ArrayList<>(List.of("organizationId", organization.toString(), "limit", "2"));
            params.addAll(List.of(filters));
            if (cursor != null) {
                params.addAll(List.of("cursor", cursor));
            }
            JsonNode page = list(bearer, params.toArray(String[]::new));
            page.get("items").forEach(item -> ids.add(item.get("id").stringValue()));
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
            assertThat(++pages).isLessThan(10);
        } while (cursor != null);
        return ids;
    }

    @Test
    @DisplayName("walks every entry newest first across pages, each line naming its account")
    void walksNewestFirstWithAccountNames() throws Exception {
        assertThat(walk()).containsExactly(receiptEntry.toString(), locationEntry.toString(), manualEntry.toString(),
                invoiceEntry.toString());

        JsonNode newest = list(bearer, "organizationId", organization.toString(), "limit", "1").get("items").get(0);
        JsonNode debit = newest.get("lines").get(0);
        assertThat(debit.get("accountCode").stringValue()).isEqualTo("1110");
        assertThat(debit.get("accountName").stringValue()).isEqualTo("Cash in Hand");
    }

    @Test
    @DisplayName("filters combine: source document type, account, location and an inclusive time window")
    void filters() throws Exception {
        assertThat(walk("sourceDocType", "MANUAL")).containsExactly(locationEntry.toString(), manualEntry.toString());
        // Entries with a line on Bank: the invoice (debit), the location entry (debit), the receipt (credit).
        assertThat(walk("accountId", bank.toString()))
                .containsExactly(receiptEntry.toString(), locationEntry.toString(), invoiceEntry.toString());
        assertThat(walk("locationId", location.toString())).containsExactly(locationEntry.toString());
        String second = base.plusSeconds(3600).toString();
        assertThat(walk("from", second, "to", second)).containsExactly(manualEntry.toString());
        assertThat(walk("sourceDocType", "MANUAL", "accountId", bank.toString())).containsExactly(locationEntry.toString());
    }

    @Test
    @DisplayName("another organization's reader, or an organization that does not exist, gets an empty page (rule 16)")
    void outOfScopeIsAnEmptyPage() throws Exception {
        UUID otherOrg = TestIdentities.organization(jdbc, "OTH");
        UUID reader = TestIdentities.account(jdbc, "reader", otherOrg);
        TestIdentities.assign(jdbc, reader, TestIdentities.role(jdbc, "RD", "Reader", otherOrg, "ACCOUNTING.READ"),
                "ORGANIZATION", otherOrg);
        String readerBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, reader);

        JsonNode foreign = list(readerBearer, "organizationId", organization.toString());
        JsonNode nonexistent = list(bearer, "organizationId", UUID.randomUUID().toString());
        assertThat(foreign.get("items")).isEmpty();
        assertThat(foreign.toString()).isEqualTo(nonexistent.toString());
    }

    @Test
    @DisplayName("a page of four costs the same statements as a page of one — lines and account names are batched")
    void pageCostDoesNotGrowWithRows() {
        long one = StatementCount.of(entityManagerFactory, () -> listQuietly("1")).statements();
        long four = StatementCount.of(entityManagerFactory, () -> listQuietly("4")).statements();
        assertThat(four).isEqualTo(one);
    }

    private JsonNode listQuietly(String limit) {
        try {
            return list(bearer, "organizationId", organization.toString(), "limit", limit);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
