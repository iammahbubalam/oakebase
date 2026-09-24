package com.oakebase.accounting;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.internal.error.AccountingError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * HTTP vertical slice for manual journal posting, and <strong>test 8</strong> — a post into a
 * closed fiscal period is rejected, and succeeds once the period is reopened.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("accounting API — journal posting")
class AccountingPostingIT extends AbstractIntegrationTest {

    private static final String ENTRIES = "/api/v1/journal-entries";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private PostingService posting;
    @Autowired
    private List<PrincipalResolver> resolvers;

    private String bearer;
    private UUID organization;
    private UUID bank;
    private UUID revenue;
    private UUID vatOutput;
    private UUID heading;
    private UUID period3;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void setUp() throws Exception {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Ledger Co') RETURNING id
                """, UUID.class, unique("LE"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        bank = account("1000", "Bank", "ASSET", "DEBIT", true);
        revenue = account("4000", "Sales Revenue", "INCOME", "CREDIT", true);
        vatOutput = account("2100", "VAT Output", "LIABILITY", "CREDIT", true);
        heading = account("1", "Assets", "ASSET", "DEBIT", false);

        JsonNode year = createYear();
        period3 = UUID.fromString(coveringPeriod(year, LocalDate.of(2026, 9, 10)));
    }

    private UUID account(String code, String name, String type, String normal, boolean postable) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, is_postable)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, name, type, normal, postable);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createYear() throws Exception {
        MvcResult result = perform(post("/api/v1/fiscal-years")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","startsOn":"2026-07-01"}
                                """.formatted(organization)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    private static String coveringPeriod(JsonNode year, LocalDate date) {
        for (JsonNode p : year.get("periods")) {
            LocalDate starts = LocalDate.parse(p.get("startsOn").stringValue());
            LocalDate ends = LocalDate.parse(p.get("endsOn").stringValue());
            if (!date.isBefore(starts) && !date.isAfter(ends)) {
                return p.get("id").stringValue();
            }
        }
        throw new IllegalStateException("no period covers " + date);
    }

    private MvcResult postEntry(String key, String occurredAt, String linesJson) throws Exception {
        MockHttpServletRequestBuilder request = post(ENTRIES)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","occurredAt":"%s","memo":"t","lines":%s}
                        """.formatted(organization, occurredAt, linesJson));
        if (key != null) {
            request = request.header("Idempotency-Key", key);
        }
        return perform(request).andReturn();
    }

    private String saleLines() {
        return """
                [{"accountId":"%s","debit":115,"credit":0},
                 {"accountId":"%s","debit":0,"credit":100},
                 {"accountId":"%s","debit":0,"credit":15}]
                """.formatted(bank, revenue, vatOutput);
    }

    private long entryCount() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ?",
                Long.class, organization);
    }

    @Test
    @DisplayName("a balanced entry posts, gets a gapless entry_no, echoes its lines")
    void postsABalancedEntry() throws Exception {
        MvcResult result = postEntry(UUID.randomUUID().toString(), "2026-09-10T10:00:00Z", saleLines());

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).contains("/api/v1/journal-entries/");
        JsonNode entry = body(result);
        assertThat(entry.get("entryNo").stringValue()).isEqualTo("JE-2026-000001");
        assertThat(entry.get("fiscalPeriodId").stringValue()).isEqualTo(period3.toString());
        assertThat(entry.get("lines")).hasSize(3);
        assertThat(entry.get("lines").get(0).get("lineNo").intValue()).isEqualTo(1);
        assertThat(entry.get("lines").get(0).get("currencyCode").stringValue()).isEqualTo("BDT");
        assertThat(entry.get("createdAt").isNull()).isFalse();
    }

    @Test
    @DisplayName("a branch from another organization is 422, a branch of the entry's own organization is accepted")
    void branchIsValidatedAgainstTheEntrysOrganization() throws Exception {
        UUID otherOrg = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Other Co') RETURNING id
                """, UUID.class, unique("OT"));
        UUID foreignBranch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ') RETURNING id
                """, UUID.class, otherOrg, unique("FB"));

        MockHttpServletRequestBuilder foreign = post(ENTRIES)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","branchId":"%s","occurredAt":"2026-09-10T10:00:00Z",
                         "memo":"t","lines":%s}
                        """.formatted(organization, foreignBranch, saleLines()));
        MvcResult refused = perform(foreign).andReturn();
        assertThat(refused.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(refused).get("code").stringValue()).isEqualTo("ACCOUNTING.ACCOUNT_ORGANIZATION_MISMATCH");
        assertThat(entryCount()).isZero();

        UUID ownBranch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ') RETURNING id
                """, UUID.class, organization, unique("MB"));
        MockHttpServletRequestBuilder ok = post(ENTRIES)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","branchId":"%s","occurredAt":"2026-09-10T10:00:00Z",
                         "memo":"t","lines":%s}
                        """.formatted(organization, ownBranch, saleLines()));
        MvcResult accepted = perform(ok).andReturn();
        assertThat(accepted.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(accepted).get("branchId").stringValue()).isEqualTo(ownBranch.toString());
    }

    @Test
    @DisplayName("an unbalanced entry is 422 and writes nothing")
    void unbalancedIs422() throws Exception {
        MvcResult result = postEntry(UUID.randomUUID().toString(), "2026-09-10T10:00:00Z", """
                [{"accountId":"%s","debit":115,"credit":0},
                 {"accountId":"%s","debit":0,"credit":100}]
                """.formatted(bank, revenue));
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.JOURNAL_NOT_BALANCED");
        assertThat(entryCount()).isZero();
    }

    @Test
    @DisplayName("a line missing accountId is a 400 validation failure, not a 422 domain error")
    void missingAccountIdIs400() throws Exception {
        MvcResult result = postEntry(UUID.randomUUID().toString(), "2026-09-10T10:00:00Z", """
                [{"debit":100,"credit":0},
                 {"accountId":"%s","debit":0,"credit":100}]
                """.formatted(revenue));
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("a line against a non-postable heading is 422")
    void headingAccountIs422() throws Exception {
        MvcResult result = postEntry(UUID.randomUUID().toString(), "2026-09-10T10:00:00Z", """
                [{"accountId":"%s","debit":100,"credit":0},
                 {"accountId":"%s","debit":0,"credit":100}]
                """.formatted(heading, revenue));
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.ACCOUNT_NOT_POSTABLE");
    }

    @Test
    @DisplayName("the Idempotency-Key header is required")
    void missingIdempotencyKeyIs428() throws Exception {
        assertThat(postEntry(null, "2026-09-10T10:00:00Z", saleLines()).getResponse().getStatus())
                .isEqualTo(428);
    }

    @Test
    @DisplayName("replaying a key returns the stored entry and creates nothing")
    void replayCreatesNothing() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = body(postEntry(key, "2026-09-10T10:00:00Z", saleLines())).get("id").stringValue();
        MvcResult replay = postEntry(key, "2026-09-10T10:00:00Z", saleLines());

        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(replay).get("id").stringValue()).isEqualTo(first);
        assertThat(entryCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("no fiscal period covers the date is 422")
    void noPeriodForDateIs422() throws Exception {
        MvcResult result = postEntry(UUID.randomUUID().toString(), "2020-01-01T00:00:00Z", saleLines());
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.NO_PERIOD_FOR_DATE");
    }

    @Test
    @DisplayName("test 8 — posting into a closed period is rejected, and works again after reopen")
    void postingIntoAClosedPeriod() throws Exception {
        perform(post("/api/v1/fiscal-periods/" + period3 + "/close")).andReturn();

        MvcResult refused = postEntry(UUID.randomUUID().toString(), "2026-09-10T10:00:00Z", saleLines());
        assertThat(refused.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(refused).get("code").stringValue()).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(entryCount()).isZero();

        perform(post("/api/v1/fiscal-periods/" + period3 + "/reopen")).andReturn();

        MvcResult ok = postEntry(UUID.randomUUID().toString(), "2026-09-10T10:00:00Z", saleLines());
        assertThat(ok.getResponse().getStatus()).isEqualTo(201);
        assertThat(entryCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("reverse posts the swapped mirror, then refuses a second reverse")
    void reverseThenRefuseSecond() throws Exception {
        JsonNode original = body(postEntry(UUID.randomUUID().toString(), "2026-09-10T10:00:00Z", saleLines()));
        String id = original.get("id").stringValue();

        MvcResult reversed = perform(post(ENTRIES + "/" + id + "/reverse")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-10T11:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversed.getResponse().getStatus()).isEqualTo(201);
        JsonNode mirror = body(reversed);
        assertThat(mirror.get("sourceDocType").stringValue()).isEqualTo("REVERSAL");
        assertThat(mirror.get("reversalOfId").stringValue()).isEqualTo(id);
        assertThat(mirror.get("entryNo").stringValue()).isEqualTo("JE-2026-000002");
        // the first line was Dr Bank 115 → now Cr Bank 115
        assertThat(mirror.get("lines").get(0).get("credit").decimalValue()).isEqualByComparingTo("115");
        assertThat(mirror.get("lines").get(0).get("debit").decimalValue()).isEqualByComparingTo("0");

        MvcResult again = perform(post(ENTRIES + "/" + id + "/reverse")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-10T12:00:00Z"}
                                """))
                .andReturn();
        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(again).get("code").stringValue()).isEqualTo("ACCOUNTING.ALREADY_REVERSED");

        assertThat(perform(get(ENTRIES + "/" + id)).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("an entry owned by a Delivery cannot be reversed through this generic endpoint — "
            + "module-auditor/definition-of-done-auditor, fifth pass, live: an ACCOUNTING.POST "
            + "holder could reverse a Delivery's own entry directly, bypassing sales' own /reverse "
            + "route and leaving its stock issue and reservation consumption never unwound even "
            + "though the ledger showed the reversal")
    void cannotReverseAnEntryOwnedByAnotherModulesDocument() throws Exception {
        UUID documentId = UUID.randomUUID();
        // One atomic statement, entry and both lines together — accounting.assert_entry_has_lines()
        // fires at statement end, not deferred to commit, so a separate later INSERT of the lines
        // (even in the same transaction) finds the entry with zero lines and refuses it.
        UUID entryId = jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at,
                         source_doc_type, source_doc_id)
                    VALUES ('DLV-OWNED-001', ?, ?, now(), 'DELIVERY', ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit FROM e,
                        (VALUES (1, ?::uuid, 1000::numeric, 0::numeric),
                                (2, ?::uuid, 0::numeric, 1000::numeric)) AS x(line_no, account_id, debit, credit)
                    RETURNING journal_entry_id
                )
                SELECT id FROM e
                """, UUID.class, organization, period3, documentId, bank, revenue);

        MvcResult result = perform(post(ENTRIES + "/" + entryId + "/reverse")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-10T11:00:00Z"}
                                """))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(result).get("code").stringValue()).isEqualTo("ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT");

        // Nothing rolled back: the original entry stands, untouched, and is still readable.
        assertThat(jdbc.queryForObject(
                "select count(*) from accounting.journal_entry where reversal_of_id = ?",
                Integer.class, entryId)).isEqualTo(0);
        assertThat(perform(get(ENTRIES + "/" + entryId)).andReturn().getResponse().getStatus())
                .isEqualTo(200);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    /**
     * Concurrency, not sequence: {@code entries.existsByReversalOfId} in
     * {@code PostingServiceImpl.reverse} is read-then-write with no lock, so two callers can both
     * pass it before either writes — {@code journal_entry_reversal_once_idx} is the database twin
     * that must still leave exactly one reversal standing, and the loser must see
     * {@code ALREADY_REVERSED}, not a generic constraint-violation conflict.
     */
    @Test
    @DisplayName("two concurrent reverses of the same entry: exactly one succeeds, the loser gets ALREADY_REVERSED")
    void concurrentReverseIsRacedNotSequenced() throws Exception {
        JsonNode original = body(postEntry(UUID.randomUUID().toString(), "2026-09-10T10:00:00Z", saleLines()));
        UUID entryId = UUID.fromString(original.get("id").stringValue());
        CurrentUser currentUser = resolvers.stream()
                .filter(r -> r.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(TestIdentities.superAdmin(jdbc)).orElseThrow();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Object> reverseAttempt = () -> {
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));
                ready.countDown();
                go.await();
                try {
                    return posting.reverse(entryId, Instant.parse("2026-09-10T11:00:00Z"));
                } catch (DomainException e) {
                    return e;
                }
            };
            Future<Object> a = pool.submit(reverseAttempt);
            Future<Object> b = pool.submit(reverseAttempt);
            ready.await();
            go.countDown();

            List<Object> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            long successes = results.stream().filter(r -> !(r instanceof Exception)).count();
            long alreadyReversed = results.stream()
                    .filter(r -> r instanceof DomainException e && e.errorCode() == AccountingError.ALREADY_REVERSED)
                    .count();

            assertThat(successes).isEqualTo(1);
            assertThat(alreadyReversed).isEqualTo(1);
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM accounting.journal_entry WHERE reversal_of_id = ?",
                    Long.class, entryId)).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }
}
