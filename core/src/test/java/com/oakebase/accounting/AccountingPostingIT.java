package com.oakebase.accounting;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PaymentAllocationService;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.internal.error.AccountingError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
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
import javax.sql.DataSource;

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
    private PaymentAllocationService allocationService;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager txManager;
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
        return UniqueCode.of(prefix);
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
    @DisplayName("a location from another organization is 422, a location of the entry's own organization is accepted")
    void locationIsValidatedAgainstTheEntrysOrganization() throws Exception {
        UUID otherOrg = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Other Co') RETURNING id
                """, UUID.class, unique("OT"));
        UUID foreignLocation = TestIdentities.locationOf(jdbc, "STORE", otherOrg, unique("FB"), "HQ", null, false);

        MockHttpServletRequestBuilder foreign = post(ENTRIES)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","locationId":"%s","occurredAt":"2026-09-10T10:00:00Z",
                         "memo":"t","lines":%s}
                        """.formatted(organization, foreignLocation, saleLines()));
        MvcResult refused = perform(foreign).andReturn();
        assertThat(refused.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(refused).get("code").stringValue()).isEqualTo("ACCOUNTING.LOCATION_NOT_FOUND");
        assertThat(entryCount()).isZero();

        UUID ownLocation = TestIdentities.locationOf(jdbc, "STORE", organization, unique("MB"), "HQ", null, false);
        MockHttpServletRequestBuilder ok = post(ENTRIES)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"organizationId":"%s","locationId":"%s","occurredAt":"2026-09-10T10:00:00Z",
                         "memo":"t","lines":%s}
                        """.formatted(organization, ownLocation, saleLines()));
        MvcResult accepted = perform(ok).andReturn();
        assertThat(accepted.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(accepted).get("lines").get(0).get("locationId").stringValue()).isEqualTo(ownLocation.toString());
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
        assertThat(mirror.get("lines").get(0).get("credit").asDecimal()).isEqualByComparingTo("115");
        assertThat(mirror.get("lines").get(0).get("debit").asDecimal()).isEqualByComparingTo("0");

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

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"DELIVERY", "GRN", "SALES_INVOICE", "SUPPLIER_INVOICE", "DIRECT_PURCHASE"})
    @DisplayName("an entry owned by one of these five document types cannot be reversed through "
            + "this generic endpoint — module-auditor/definition-of-done-auditor, fifth and sixth "
            + "passes, live: DELIVERY/GRN bypass their own module's stock/reservation unwind; "
            + "SALES_INVOICE reversal leaves the invoice UNPAID with its delivery permanently "
            + "unbillable and a customer's credit exposure silently understated; DIRECT_PURCHASE "
            + "reversal zeroes the GL inventory account while the stock it paid for stays on hand — "
            + "SUPPLIER_INVOICE is blocked by the same structural reasoning as SALES_INVOICE")
    void cannotReverseAnEntryOwnedByAnotherModulesDocument(String sourceDocType) throws Exception {
        UUID documentId = UUID.randomUUID();
        // One atomic statement, entry and both lines together — accounting.assert_entry_has_lines()
        // fires at statement end, not deferred to commit, so a separate later INSERT of the lines
        // (even in the same transaction) finds the entry with zero lines and refuses it.
        UUID entryId = jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at,
                         source_doc_type, source_doc_id)
                    VALUES (?, ?, ?, now(), ?, ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit FROM e,
                        (VALUES (1, ?::uuid, 1000::numeric, 0::numeric),
                                (2, ?::uuid, 0::numeric, 1000::numeric)) AS x(line_no, account_id, debit, credit)
                    RETURNING journal_entry_id
                )
                SELECT id FROM e
                """, UUID.class, "OWNED-" + sourceDocType, organization, period3, sourceDocType,
                documentId, bank, revenue);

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

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PAYMENT", "RECEIPT"})
    @DisplayName("an entry owned by a PAYMENT or RECEIPT remains reversible through this generic "
            + "endpoint — neither has an allocation in force to desync in this seeded case (the "
            + "ENTRY_HAS_ALLOCATIONS guard, tested separately, is what protects the case where one "
            + "does), so there is nothing for the ENTRY_OWNED_BY_DOCUMENT denylist to correctly "
            + "block here; asserted explicitly so a future widening of the denylist doesn't silently "
            + "start rejecting these too")
    void remainsReversibleWhenOwnedByAPaymentOrReceiptWithNoAllocations(String sourceDocType)
            throws Exception {
        UUID documentId = UUID.randomUUID();
        UUID entryId = jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at,
                         source_doc_type, source_doc_id)
                    VALUES (?, ?, ?, now(), ?, ?) RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit FROM e,
                        (VALUES (1, ?::uuid, 1000::numeric, 0::numeric),
                                (2, ?::uuid, 0::numeric, 1000::numeric)) AS x(line_no, account_id, debit, credit)
                    RETURNING journal_entry_id
                )
                SELECT id FROM e
                """, UUID.class, "STILL-" + sourceDocType, organization, period3, sourceDocType,
                documentId, bank, revenue);

        MvcResult result = perform(post(ENTRIES + "/" + entryId + "/reverse")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-10T11:00:00Z"}
                                """))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject(
                "select count(*) from accounting.journal_entry where reversal_of_id = ?",
                Integer.class, entryId)).isEqualTo(1);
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

    private int lockWaiters() {
        return jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where wait_event_type = 'Lock' and datname = current_database()
                  and cardinality(pg_blocking_pids(pid)) > 0
                """, Integer.class);
    }

    /** Deterministic, not timing-based: waits until Postgres itself reports {@code n} sessions
     *  genuinely blocked on a lock, rather than racing two threads and hoping they overlap. */
    private void awaitWaiters(int n) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (lockWaiters() < n) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("never saw " + n + " lock waiters");
            }
            Thread.sleep(20);
        }
    }

    /**
     * {@code reverse}'s own entry-then-period lock order used to invert {@code
     * CustomerReceiptService.doRecord}'s path to {@link AllocationServiceImpl} (period-then-entry) —
     * module-auditor/definition-of-done-auditor, sixth pass, live (deterministic blocker-connection
     * reproduction, mutation-tested: reverting just the period-before-entry ordering reliably
     * reproduces the 503 deadlock this test now proves is gone). {@code reverse} also allocates its
     * {@code entry_no} (locking the {@code JOURNAL_ENTRY} sequence row) before the entry lock now,
     * matching the receipt path's own order fully — not because a live deadlock was found this way
     * (mutation-tested with two different thread-start orderings; neither reproduced one, because
     * period is the shared first lock on both paths and is held to commit, which already rules out a
     * cycle between exactly these two callers regardless of what happens afterward), but as
     * defense-in-depth against a third caller that doesn't share period as its own first lock.
     * Exercised at the service layer, not HTTP: after round 6's P1 fix, every invoice-type {@code
     * sourceDocType} is denylisted from the generic {@code /journal-entries/{id}/reverse} endpoint,
     * which closes this exact race for any caller going through {@code ManualJournalService} — but
     * {@code PostingService.reverse} itself is still a published {@code api/command} method any
     * future caller (a credit-note mechanism, say) could reach directly, and the lock-order fix
     * belongs at that layer, not the HTTP guard. {@code sourceDocType} here is deliberately not one
     * of the five denylisted values, since this test seeds the entry with raw SQL and calls {@code
     * PostingService}/{@code PaymentAllocationService} directly — it is proving the service layer's
     * own lock order, not re-proving P1's HTTP guard.
     */
    @Test
    @DisplayName("PostingService.reverse and PaymentAllocationService.allocate racing the same "
            + "entry/period/sequence triple do not deadlock — both lock period, then sequence, "
            + "then entry")
    void reverseAndAllocateOnTheSameEntryDoNotDeadlock() throws Exception {
        UUID customer = UUID.randomUUID();
        // The invoice and the receipt are real open items: lines on the receivable control account that name the
        // customer. (This fixture used to put the "invoice" on a bank account and the "receipt" on no customer line at
        // all - the old engine never looked; the line-based one, rightly, finds nothing open there.)
        UUID receivable = account("1200", "Accounts Receivable", "ASSET", "DEBIT", true);
        jdbc.update("UPDATE accounting.account SET role = 'AR_CONTROL' WHERE id = ?", receivable);
        UUID invoiceEntryId = jdbc.queryForObject("""
                WITH e AS (
                    INSERT INTO accounting.journal_entry
                        (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
                    VALUES (?, ?, ?, now(), 'TEST_INVOICE') RETURNING id
                ), l AS (
                    INSERT INTO accounting.journal_line
                        (journal_entry_id, line_no, account_id, debit, credit, customer_id)
                    SELECT e.id, x.line_no, x.account_id, x.debit, x.credit, x.customer_id FROM e,
                        (VALUES (1, ?::uuid, 1000::numeric, 0::numeric, ?::uuid),
                                (2, ?::uuid, 0::numeric, 1000::numeric, null::uuid))
                            AS x(line_no, account_id, debit, credit, customer_id)
                    RETURNING 1
                )
                SELECT id FROM e
                """, UUID.class, unique("RACE-INV"), organization, period3, receivable, customer, revenue);

        CurrentUser currentUser = resolvers.stream()
                .filter(r -> r.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(TestIdentities.superAdmin(jdbc)).orElseThrow();

        // Blocking fiscal_period directly does not force the real collision: reverse's first lock
        // and the receipt path's first lock are both the period, so neither is forced to already be
        // holding something the other wants. Both paths also touch platform.document_sequence for
        // the JOURNAL_ENTRY series a step later (allocateEntryNo) — blocking that instead forces
        // both sides to have already taken every lock before it (the period) before either can
        // proceed toward the entry, which is what actually produces the cross-order collision if one
        // still existed. Matches the audit's own working reproduction. The row must exist before it
        // can be locked — INSERT ... ON CONFLICT DO NOTHING mirrors SequenceServiceImpl's own
        // idempotent seed, matching whatever fiscal-year label period3 actually carries.
        String fiscalYearLabel = jdbc.queryForObject(
                "select fy.label from accounting.fiscal_year fy "
                        + "join accounting.fiscal_period fp on fp.fiscal_year_id = fy.id where fp.id = ?",
                String.class, period3);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement seed = blocker.prepareStatement("""
                    INSERT INTO platform.document_sequence (scope_id, series, period_key, prefix)
                    VALUES (?, 'JOURNAL_ENTRY', ?, 'JE-') ON CONFLICT DO NOTHING
                    """)) {
                seed.setObject(1, organization);
                seed.setString(2, fiscalYearLabel);
                seed.execute();
            }
            try (PreparedStatement ps = blocker.prepareStatement(
                    "select 1 from platform.document_sequence "
                            + "where scope_id = ? and series = 'JOURNAL_ENTRY' and period_key = ? for update")) {
                ps.setObject(1, organization);
                ps.setString(2, fiscalYearLabel);
                ps.executeQuery();
            }

            // receiptThenAllocate is started FIRST and awaited into the sequence-row queue before
            // reverse ever starts — deliberately, so it always queues ahead of reverse on the
            // contended sequence row. This is the interleaving that actually exposes an
            // entry-before-sequence ordering in reverse: reverse takes its entry lock immediately
            // (uncontested, nothing else holds it yet) and only then queues behind the already-
            // waiting receipt on the sequence row — meaning receipt, once served, reaches for the
            // entry lock while reverse still holds it and is itself stuck waiting on receipt's
            // sequence lock. Starting reverse first instead would let it win the sequence row purely
            // by FIFO arrival order every time, which proves nothing about the entry/sequence
            // ordering specifically (verified: doing so let a real ordering bug survive mutation
            // testing undetected).
            //
            // post() and allocate() called separately would each open their own transaction and
            // release the period lock before allocate() ever ran — nothing like the real race this
            // proves. TransactionTemplate wraps both in one transaction, matching how
            // CustomerReceiptService.doRecord itself calls both from inside its own @Transactional
            // boundary.
            TransactionTemplate tx = new TransactionTemplate(txManager);
            Future<Object> receiptThenAllocate = pool.submit(() -> {
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));
                try {
                    return tx.execute(_ -> {
                        JournalEntryView receiptEntry = posting.post(new JournalCommand(
                                organization, null, null, Instant.parse("2026-09-10T12:00:00Z"), "TEST_RECEIPT",
                                null, "t", List.of(
                                        new JournalLineCommand(bank, new BigDecimal("1000"), null,
                                                null, null, null, null, null),
                                        new JournalLineCommand(receivable, null, new BigDecimal("1000"),
                                                customer, null, null, null, null))));
                        return allocationService.allocate(receiptEntry.id(), invoiceEntryId, customer,
                                null, new BigDecimal("1000"), currentUser.id());
                    });
                } catch (DomainException e) {
                    return e;
                }
            });
            awaitWaiters(1); // receipt holds period, waits on the sequence row, ahead of reverse

            Future<Object> reverse = pool.submit(() -> {
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));
                try {
                    return posting.reverse(invoiceEntryId, Instant.parse("2026-09-10T11:00:00Z"));
                } catch (DomainException e) {
                    return e;
                }
            });
            awaitWaiters(2); // reverse holds period + entry too, now also waits on the sequence row
            blocker.rollback();

            Object reverseResult = reverse.get(20, TimeUnit.SECONDS);
            Object allocateResult = receiptThenAllocate.get(20, TimeUnit.SECONDS);
            // No deadlock means the race resolves to one clean, deterministic business outcome —
            // not that both calls succeed. Whichever call reaches the shared period lock first runs
            // to completion (including taking the entry's own lock) before the other's period-wait
            // resolves, so exactly one of two legitimate outcomes happens: reverse wins and allocate
            // correctly sees ALREADY_REVERSED (plan 13's own guard), or allocate wins and reverse
            // correctly sees ENTRY_HAS_ALLOCATIONS. Either is a real business rule doing its job.
            // The only wrong outcome is a 503 COMMON.CONCURRENT_CONTENTION on either side — the
            // ordinary lock queue resolving the race is exactly what "no deadlock" means here.
            boolean reverseWon = !(reverseResult instanceof Exception);
            boolean allocateWon = !(allocateResult instanceof Exception);
            assertThat(reverseWon ^ allocateWon)
                    .as("exactly one side should win — reverse: %s, allocate: %s",
                            reverseResult, allocateResult)
                    .isTrue();
            if (reverseWon) {
                assertThat(allocateResult).as("allocate: " + allocateResult)
                        .isInstanceOf(DomainException.class);
                assertThat(((DomainException) allocateResult).errorCode())
                        .isEqualTo(AccountingError.ALREADY_REVERSED);
            } else {
                assertThat(reverseResult).as("reverse: " + reverseResult)
                        .isInstanceOf(DomainException.class);
                assertThat(((DomainException) reverseResult).errorCode())
                        .isEqualTo(AccountingError.ENTRY_HAS_ALLOCATIONS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * {@code resolvePeriod} narrows {@code lock_timeout} to bound the period row's {@code FOR
     * UPDATE} wait, then restores whatever value was in effect before narrowing it — round 3 fixed
     * this exact leak once already in {@code SequenceServiceImpl} ({@code SET LOCAL} lasts until
     * commit/rollback, not the next statement), and module-auditor's fifth pass found the identical
     * bug freshly introduced a second time, here, independently. No prior test asserted the restore
     * actually happens; this one reads {@code current_setting('lock_timeout')} before and after a
     * real posting, in the same transaction/session, so a narrowed-and-never-restored value would
     * be directly observable rather than merely reasoned about.
     */
    @Test
    @DisplayName("lock_timeout is restored to whatever it was before posting narrowed it, not left "
            + "at the narrowed value for the rest of the transaction")
    void lockTimeoutIsRestoredAfterPosting() {
        CurrentUser currentUser = resolvers.stream()
                .filter(r -> r.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(TestIdentities.superAdmin(jdbc)).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));

        TransactionTemplate tx = new TransactionTemplate(txManager);
        List<String> readings = tx.execute(_ -> {
            String before = jdbc.queryForObject("SELECT current_setting('lock_timeout')", String.class);
            posting.post(new JournalCommand(organization, null, null, Instant.parse("2026-09-10T10:00:00Z"),
                    "MANUAL", null, "t", List.of(
                            new JournalLineCommand(bank, new BigDecimal("100"), null,
                                    null, null, null, null, null),
                            new JournalLineCommand(revenue, null, new BigDecimal("100"),
                                    null, null, null, null, null))));
            String after = jdbc.queryForObject("SELECT current_setting('lock_timeout')", String.class);
            return List.of(before, after);
        });

        assertThat(readings).isNotNull();
        assertThat(readings.get(1)).as("lock_timeout after posting should equal its value before")
                .isEqualTo(readings.get(0));
        // The restore matters specifically because narrowing happens: confirm this test actually
        // exercises a real narrow-then-restore, not two readings of an already-identical value that
        // was never touched at all.
        assertThat(readings.get(0)).isNotEqualTo("5s");
    }
}
