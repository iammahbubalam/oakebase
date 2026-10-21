package com.oakebase.accounting;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.type.SourceDocType;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Control accounts are not posted by hand (core plan 43, X0; study finding 5), end to end: a manual journal that names
 * inventory, goods-received-not-invoiced or a tax account is refused for everyone; one that names a receivable or
 * payable is refused unless it names the party <em>and</em> the caller holds {@code ACCOUNTING.CONTROL_ADJUST}; an
 * ordinary account is untouched. Fixtures are raw SQL, so the rule is proved against what the database holds.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("manual journals and control accounts")
class ControlAccountPostingIT extends AbstractIntegrationTest {

    private static final String SYSTEM_ONLY = "ACCOUNTING.ACCOUNT_SYSTEM_ONLY";
    private static final String NEEDS_PARTY = "ACCOUNTING.CONTROL_ADJUSTMENT_NEEDS_PARTY";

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

    private UUID orgA;
    private UUID orgB;
    private UUID inventory;
    private UUID grni;
    private UUID vat;
    private UUID receivable;
    private UUID payable;
    private UUID bank;
    private UUID revenue;
    private UUID receivableOfB;

    private String root;
    private String poster;
    private String adjuster;
    private String adjusterAtAOnly;
    private final UUID customer = UUID.randomUUID();
    private final UUID supplier = UUID.randomUUID();

    @BeforeEach
    void seed() {
        orgA = TestIdentities.organization(jdbc, "CAA");
        orgB = TestIdentities.organization(jdbc, "CAB");
        TestIdentities.withBooks(jdbc, orgA);
        TestIdentities.withBooks(jdbc, orgB);
        inventory = account(orgA, "INVENTORY");
        grni = newAccount(orgA, "2050", "GRNI", "LIABILITY", "CREDIT", "GRNI");
        vat = newAccount(orgA, "2100", "VAT Output", "LIABILITY", "CREDIT", "VAT_OUTPUT");
        receivable = newAccount(orgA, "1200", "Receivables", "ASSET", "DEBIT", "AR_CONTROL");
        payable = newAccount(orgA, "2000", "Payables", "LIABILITY", "CREDIT", "AP_CONTROL");
        bank = newAccount(orgA, "1000", "Bank", "ASSET", "DEBIT", "BANK");
        revenue = newAccount(orgA, "4000", "Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        receivableOfB = newAccount(orgB, "1200", "Receivables", "ASSET", "DEBIT", "AR_CONTROL");
        newAccount(orgB, "4000", "Revenue", "INCOME", "CREDIT", "SALES_REVENUE");

        root = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        poster = bearerFor("ORGANIZATION", orgA, orgA, "ACCOUNTING.READ", "ACCOUNTING.POST");
        adjuster = bearerFor("ORGANIZATION", orgA, orgA, "ACCOUNTING.READ", "ACCOUNTING.POST", "ACCOUNTING.CONTROL_ADJUST");
        adjusterAtAOnly = bearerForTwo();
    }

    private UUID account(UUID organization, String role) {
        return jdbc.queryForObject("SELECT id FROM accounting.account WHERE organization_id = ? AND role = ?",
                UUID.class, organization, role);
    }

    private UUID newAccount(UUID organization, String code, String name, String type, String normal, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, name, type, normal, role);
    }

    private String bearerFor(String scopeType, UUID scopeId, UUID organization, String... permissions) {
        UUID user = TestIdentities.account(jdbc, "ctl", organization);
        UUID role = TestIdentities.role(jdbc, "CTLROLE", "Control role", organization, permissions);
        TestIdentities.assign(jdbc, user, role, scopeType, scopeId);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, user);
    }

    /** POST at both organizations, CONTROL_ADJUST at A only. */
    private String bearerForTwo() {
        UUID user = TestIdentities.account(jdbc, "ctl2", orgA);
        UUID postBoth = TestIdentities.role(jdbc, "CTLPOST", "Post", orgA, "ACCOUNTING.READ", "ACCOUNTING.POST");
        UUID adjustAtA = TestIdentities.role(jdbc, "CTLADJ", "Adjust", orgA, "ACCOUNTING.CONTROL_ADJUST");
        TestIdentities.assign(jdbc, user, postBoth, "ORGANIZATION", orgA);
        TestIdentities.assign(jdbc, user, postBoth, "ORGANIZATION", orgB);
        TestIdentities.assign(jdbc, user, adjustAtA, "ORGANIZATION", orgA);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, user);
    }

    // ------------------------------------------------------------------ never by hand

    @ParameterizedTest(name = "{0} as {1}")
    @CsvSource({"inventory,MANUAL", "inventory,OPENING_BALANCE", "grni,MANUAL", "vat,MANUAL"})
    @DisplayName("inventory, goods-received-not-invoiced and tax accounts refuse a manual line - from anyone, on either manual type")
    void neverByHand(String which, String sourceType) throws Exception {
        UUID control = switch (which) {
            case "inventory" -> inventory;
            case "grni" -> grni;
            default -> vat;
        };
        int before = entries();

        for (String who : new String[]{root, adjuster, poster}) {
            MvcResult refused = post(who, orgA, sourceType, line(control, "100", null, null, null), line(bank, null, "100", null, null));
            assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(422);
            assertThat(code(refused)).isEqualTo(SYSTEM_ONLY);
            // Even with a party named: naming one cannot open an account that has no sub-ledger of that kind.
            MvcResult named = post(who, orgA, sourceType, line(control, "100", null, customer, null), line(bank, null, "100", null, null));
            assertThat(code(named)).isEqualTo(SYSTEM_ONLY);
        }
        assertThat(entries()).as("nothing was posted").isEqualTo(before);
    }

    // ------------------------------------------------------------------ receivables and payables

    @Test
    @DisplayName("a receivable line must name a customer - and only a customer")
    void receivableNamesItsCustomer() throws Exception {
        MvcResult none = post(root, orgA, "MANUAL", line(receivable, "50", null, null, null), line(revenue, null, "50", null, null));
        MvcResult wrongKind = post(root, orgA, "MANUAL", line(receivable, "50", null, null, supplier), line(revenue, null, "50", null, null));

        MvcResult both = post(root, orgA, "MANUAL", line(receivable, "50", null, customer, supplier), line(revenue, null, "50", null, null));

        for (MvcResult refused : new MvcResult[]{none, wrongKind, both}) {
            assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(422);
            assertThat(code(refused)).isEqualTo(NEEDS_PARTY);
        }
        assertThat(entries()).isZero();
    }

    @Test
    @DisplayName("a payable line must name a supplier - and only a supplier")
    void payableNamesItsSupplier() throws Exception {
        MvcResult none = post(root, orgA, "MANUAL", line(payable, null, "50", null, null), line(revenue, "50", null, null, null));
        MvcResult wrongKind = post(root, orgA, "MANUAL", line(payable, null, "50", customer, null), line(revenue, "50", null, null, null));

        for (MvcResult refused : new MvcResult[]{none, wrongKind}) {
            assertThat(code(refused)).isEqualTo(NEEDS_PARTY);
        }
        assertThat(entries()).isZero();
    }

    @Test
    @DisplayName("naming the customer is not enough without ACCOUNTING.CONTROL_ADJUST: an ordinary poster gets 403")
    void adjustmentNeedsThePermission() throws Exception {
        MvcResult refused = post(poster, orgA, "MANUAL", line(receivable, "50", null, customer, null), line(revenue, null, "50", null, null));

        assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(403);
        assertThat(entries()).isZero();
    }

    @Test
    @DisplayName("a holder of CONTROL_ADJUST adjusts a customer's receivable and a supplier's payable; the line carries its party")
    void adjusterPostsWithTheParty() throws Exception {
        MvcResult receivableAdjustment = post(adjuster, orgA, "MANUAL",
                line(receivable, "50", null, customer, null), line(revenue, null, "50", null, null));
        MvcResult payableAdjustment = post(adjuster, orgA, "MANUAL",
                line(payable, null, "70", null, supplier), line(revenue, "70", null, null, null));

        assertThat(receivableAdjustment.getResponse().getStatus()).as(body(receivableAdjustment)).isEqualTo(201);
        assertThat(payableAdjustment.getResponse().getStatus()).as(body(payableAdjustment)).isEqualTo(201);
        assertThat(jdbc.queryForMap("""
                SELECT party_type, party_id FROM accounting.journal_line WHERE journal_entry_id = ?::uuid AND account_id = ?
                """, id(receivableAdjustment), receivable)).containsEntry("party_type", "CUSTOMER").containsEntry("party_id", customer);
        assertThat(jdbc.queryForMap("""
                SELECT party_type, party_id FROM accounting.journal_line WHERE journal_entry_id = ?::uuid AND account_id = ?
                """, id(payableAdjustment), payable)).containsEntry("party_type", "SUPPLIER").containsEntry("party_id", supplier);
    }

    @Test
    @DisplayName("a super admin may adjust a named party too")
    void superAdminAdjusts() throws Exception {
        MvcResult posted = post(root, orgA, "MANUAL", line(receivable, "50", null, customer, null), line(revenue, null, "50", null, null));

        assertThat(posted.getResponse().getStatus()).as(body(posted)).isEqualTo(201);
    }

    @Test
    @DisplayName("CONTROL_ADJUST is held per organization: with it at A and not at B, an adjustment at B is refused")
    void adjustmentPermissionIsScoped() throws Exception {
        MvcResult atA = post(adjusterAtAOnly, orgA, "MANUAL", line(receivable, "50", null, customer, null), line(revenue, null, "50", null, null));
        MvcResult atB = post(adjusterAtAOnly, orgB, "MANUAL", line(receivableOfB, "50", null, customer, null),
                line(account(orgB, "SALES_REVENUE"), null, "50", null, null));

        assertThat(atA.getResponse().getStatus()).as(body(atA)).isEqualTo(201);
        assertThat(atB.getResponse().getStatus()).as(body(atB)).isEqualTo(403);
    }

    @Test
    @DisplayName("a payable adjustment needs CONTROL_ADJUST as much as a receivable one: a POST-only user gets 403 (audit finding)")
    void payableAdjustmentNeedsThePermission() throws Exception {
        MvcResult refused = post(poster, orgA, "MANUAL", line(payable, null, "70", null, supplier), line(revenue, "70", null, null, null));

        assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(403);
        assertThat(entries()).isZero();
    }

    @Test
    @DisplayName("without CONTROL_ADJUST the answer is 403 whatever the line says - a rule message must not tell a caller what kind of account an id is (audit finding)")
    void permissionIsCheckedBeforeTheRuleMessage() throws Exception {
        MvcResult noParty = post(poster, orgA, "MANUAL", line(receivable, "50", null, null, null), line(revenue, null, "50", null, null));
        MvcResult wrongParty = post(poster, orgA, "MANUAL", line(payable, null, "50", customer, null), line(revenue, "50", null, null, null));

        for (MvcResult refused : new MvcResult[]{noParty, wrongParty}) {
            assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(403);
            assertThat(body(refused)).doesNotContain("receivable").doesNotContain("payable");
        }
    }

    @Test
    @DisplayName("a replayed Idempotency-Key returns the stored answer even if the permission has since gone: the check is inside the idempotent action")
    void replayReturnsTheStoredAnswer() throws Exception {
        UUID user = TestIdentities.account(jdbc, "rpl", orgA);
        UUID role = TestIdentities.role(jdbc, "RPLROLE", "Replay", orgA, "ACCOUNTING.READ", "ACCOUNTING.POST", "ACCOUNTING.CONTROL_ADJUST");
        TestIdentities.assign(jdbc, user, role, "ORGANIZATION", orgA);
        String bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, user);
        String key = UUID.randomUUID().toString();

        MvcResult first = postWithKey(bearer, key, orgA, line(receivable, "50", null, customer, null), line(revenue, null, "50", null, null));
        assertThat(first.getResponse().getStatus()).as(body(first)).isEqualTo(201);
        jdbc.update("DELETE FROM identity.role_permission WHERE role_id = ? AND permission_code = 'ACCOUNTING.CONTROL_ADJUST'", role);

        MvcResult fresh = post(bearer, orgA, "MANUAL", line(receivable, "50", null, customer, null), line(revenue, null, "50", null, null));
        MvcResult replay = postWithKey(bearer, key, orgA, line(receivable, "50", null, customer, null), line(revenue, null, "50", null, null));

        assertThat(fresh.getResponse().getStatus()).as("the permission really is gone").isEqualTo(403);
        assertThat(replay.getResponse().getStatus()).as(body(replay)).isEqualTo(201);
        assertThat(id(replay)).isEqualTo(id(first));
        assertThat(entries()).as("the replay wrote nothing more").isEqualTo(1);
    }

    // ------------------------------------------------------------------ the posting engine's half

    @Test
    @DisplayName("inventory is posted only by documents that move stock, whoever chose the account (a tax code can name any account id - audit finding)")
    void inventoryOnlyFromStockDocuments() {
        CurrentUser admin = resolvers.stream().filter(r -> r.type() == PrincipalType.STAFF).findFirst().orElseThrow()
                .resolve(TestIdentities.superAdmin(jdbc)).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(admin, null, List.of()));
        int before = entries();
        Instant when = Instant.now().minus(1, ChronoUnit.HOURS);

        for (String type : new String[]{SourceDocType.SUPPLIER_INVOICE, SourceDocType.SALES_INVOICE, SourceDocType.PAYMENT,
                SourceDocType.RECEIPT, "MANUAL"}) {
            assertThatThrownBy(() -> posting.post(inventoryDebit(type, when))).as(type)
                    .isInstanceOfSatisfying(DomainException.class,
                            e -> assertThat(e.errorCode().code()).isEqualTo(SYSTEM_ONLY));
        }
        assertThat(entries()).as("a refusal writes nothing").isEqualTo(before);

        for (String type : new String[]{SourceDocType.GRN, SourceDocType.DELIVERY, SourceDocType.DIRECT_PURCHASE,
                SourceDocType.STOCK_ADJUSTMENT, SourceDocType.TRANSIT_LOSS, SourceDocType.OPENING_STOCK}) {
            assertThat(posting.post(inventoryDebit(type, when)).lines()).as(type).hasSize(2);
        }
        assertThat(entries()).isEqualTo(before + 6);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private JournalCommand inventoryDebit(String sourceDocType, Instant when) {
        return new JournalCommand(orgA, null, null, when, sourceDocType, null, "m", List.of(
                new JournalLineCommand(inventory, new BigDecimal("10"), BigDecimal.ZERO, null, null, null, null, null),
                new JournalLineCommand(bank, BigDecimal.ZERO, new BigDecimal("10"), null, null, null, null, null)));
    }

    // ------------------------------------------------------------------ a control role needs a clean account

    @Test
    @DisplayName("an account that already carries hand-posted lines cannot become a control account; a clean one can, and may later take an ordinary role (audit finding)")
    void controlRoleNeedsACleanAccount() throws Exception {
        UUID used = newAccount(orgA, "9100", "Used", "ASSET", "DEBIT", null);
        UUID clean = newAccount(orgA, "9200", "Clean", "ASSET", "DEBIT", null);
        assertThat(post(poster, orgA, "MANUAL", line(used, "100", null, null, null), line(revenue, null, "100", null, null))
                .getResponse().getStatus()).isEqualTo(201);

        MvcResult refused = updateAccount(used, "Used", "VAT_INPUT");
        MvcResult accepted = updateAccount(clean, "Clean", "VAT_INPUT");
        MvcResult ordinaryAfter = updateAccount(clean, "Clean", "CASH");

        assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(409);
        assertThat(code(refused)).isEqualTo("ACCOUNTING.ACCOUNT_IN_USE");
        assertThat(jdbc.queryForMap("SELECT role, posting_restriction FROM accounting.account WHERE id = ?", used))
                .containsEntry("role", null).containsEntry("posting_restriction", "ANY");
        assertThat(accepted.getResponse().getStatus()).as(body(accepted)).isEqualTo(200);
        assertThat(node(accepted).get("postingRestriction").stringValue()).isEqualTo("SYSTEM_ONLY");
        assertThat(ordinaryAfter.getResponse().getStatus()).as(body(ordinaryAfter)).isEqualTo(200);
        assertThat(node(ordinaryAfter).get("postingRestriction").stringValue()).as("and it stays tight").isEqualTo("SYSTEM_ONLY");
    }

    @Test
    @DisplayName("renaming a control account that carries postings is still fine - only taking a new control role is refused")
    void renamingAUsedControlAccount() throws Exception {
        assertThat(post(adjuster, orgA, "MANUAL", line(receivable, "50", null, customer, null), line(revenue, null, "50", null, null))
                .getResponse().getStatus()).isEqualTo(201);

        MvcResult renamed = updateAccount(receivable, "Trade receivables", "AR_CONTROL");

        assertThat(renamed.getResponse().getStatus()).as(body(renamed)).isEqualTo(200);
        assertThat(node(renamed).get("name").stringValue()).isEqualTo("Trade receivables");
    }

    private MvcResult updateAccount(UUID account, String name, String role) throws Exception {
        String etag = send("GET", root, "/api/v1/accounts/" + account, null, null).getResponse().getHeader("ETag");
        return send("PUT", root, "/api/v1/accounts/" + account,
                "{\"name\":\"" + name + "\",\"postable\":true,\"role\":\"" + role + "\"}", etag);
    }

    // ------------------------------------------------------------------ what did not change

    @Test
    @DisplayName("an ordinary account takes a manual line from an ordinary poster, as before")
    void ordinaryAccountsAreUntouched() throws Exception {
        MvcResult posted = post(poster, orgA, "MANUAL", line(bank, "100", null, null, null), line(revenue, null, "100", null, null));

        assertThat(posted.getResponse().getStatus()).as(body(posted)).isEqualTo(201);
        assertThat(node(posted).get("entryKind").stringValue()).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("another organization's account is still refused as a mismatch, not described as a control account")
    void otherOrganizationsAccountKeepsItsError() throws Exception {
        // The poster holds no CONTROL_ADJUST: if the control rule looked at B's account it would answer 403 here, and the
        // difference between "403" and "mismatch" would say what kind of account that other organization's id is.
        for (String who : new String[]{root, poster}) {
            MvcResult refused = post(who, orgA, "MANUAL", line(receivableOfB, "50", null, customer, null), line(revenue, null, "50", null, null));

            assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(422);
            assertThat(code(refused)).isEqualTo("ACCOUNTING.ACCOUNT_ORGANIZATION_MISMATCH");
        }
    }

    // ------------------------------------------------------------------ re-mapping is no way round

    @Test
    @DisplayName("clearing a control account's role through the API does not open it to manual journals")
    void clearingTheRoleDoesNotOpenTheAccount() throws Exception {
        MvcResult loaded = send("GET", root, "/api/v1/accounts/" + inventory, null, null);
        assertThat(node(loaded).get("postingRestriction").stringValue()).isEqualTo("SYSTEM_ONLY");
        String etag = loaded.getResponse().getHeader("ETag");

        MvcResult cleared = send("PUT", root, "/api/v1/accounts/" + inventory,
                "{\"name\":\"Stock\",\"postable\":true,\"role\":null}", etag);
        assertThat(cleared.getResponse().getStatus()).as(body(cleared)).isEqualTo(200);
        assertThat(node(cleared).get("postingRestriction").stringValue()).isEqualTo("SYSTEM_ONLY");

        MvcResult refused = post(root, orgA, "MANUAL", line(inventory, "100", null, null, null), line(bank, null, "100", null, null));
        assertThat(code(refused)).isEqualTo(SYSTEM_ONLY);
    }

    @Test
    @DisplayName("the account view says which accounts are system-only")
    void viewExposesTheRestriction() throws Exception {
        assertThat(node(send("GET", root, "/api/v1/accounts/" + receivable, null, null)).get("postingRestriction").stringValue())
                .isEqualTo("SYSTEM_ONLY");
        assertThat(node(send("GET", root, "/api/v1/accounts/" + bank, null, null)).get("postingRestriction").stringValue())
                .isEqualTo("ANY");
    }

    // ------------------------------------------------------------------ the kind of entry

    @Test
    @DisplayName("an opening-balance entry is OPENING, a manual one NORMAL, and a reversal keeps its original's kind")
    void entryKind() throws Exception {
        MvcResult opening = post(root, orgA, "OPENING_BALANCE", line(bank, "100", null, null, null),
                line(account(orgA, "OPENING_BALANCE_EQUITY"), null, "100", null, null));
        MvcResult manual = post(root, orgA, "MANUAL", line(bank, "100", null, null, null), line(revenue, null, "100", null, null));
        assertThat(opening.getResponse().getStatus()).as(body(opening)).isEqualTo(201);

        MvcResult reversal = send("POST", root, "/api/v1/journal-entries/" + id(opening) + "/reverse",
                "{\"occurredAt\":\"" + now() + "\"}", null);

        assertThat(node(opening).get("entryKind").stringValue()).isEqualTo("OPENING");
        assertThat(node(manual).get("entryKind").stringValue()).isEqualTo("NORMAL");
        assertThat(reversal.getResponse().getStatus()).as(body(reversal)).isEqualTo(201);
        assertThat(node(reversal).get("entryKind").stringValue()).isEqualTo("OPENING");
        assertThat(jdbc.queryForObject("SELECT entry_kind FROM accounting.journal_entry WHERE id = ?::uuid", String.class, id(opening)))
                .isEqualTo("OPENING");
    }

    // ------------------------------------------------------------------ helpers

    private int entries() {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id IN (?, ?)",
                Integer.class, orgA, orgB);
    }

    private static String now() {
        return Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static String line(UUID account, String debit, String credit, UUID customer, UUID supplier) {
        StringBuilder text = new StringBuilder("{\"accountId\":\"" + account + "\"");
        if (debit != null) {
            text.append(",\"debit\":").append(debit);
        }
        if (credit != null) {
            text.append(",\"credit\":").append(credit);
        }
        if (customer != null) {
            text.append(",\"customerId\":\"").append(customer).append("\"");
        }
        if (supplier != null) {
            text.append(",\"supplierId\":\"").append(supplier).append("\"");
        }
        return text.append("}").toString();
    }

    private MvcResult post(String bearer, UUID organization, String sourceType, String... lines) throws Exception {
        String payload = "{\"organizationId\":\"" + organization + "\",\"occurredAt\":\"" + now() + "\",\"sourceDocType\":\""
                + sourceType + "\",\"memo\":\"m\",\"lines\":[" + String.join(",", lines) + "]}";
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post("/api/v1/journal-entries")
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(payload);
        return mvc.perform(request).andReturn();
    }

    private MvcResult postWithKey(String bearer, String key, UUID organization, String... lines) throws Exception {
        String payload = "{\"organizationId\":\"" + organization + "\",\"occurredAt\":\"" + now()
                + "\",\"sourceDocType\":\"MANUAL\",\"memo\":\"m\",\"lines\":[" + String.join(",", lines) + "]}";
        return mvc.perform(MockMvcRequestBuilders.post("/api/v1/journal-entries")
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn();
    }

    private MvcResult send(String method, String bearer, String path, String payload, String ifMatch) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(
                        org.springframework.http.HttpMethod.valueOf(method), path)
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            request.header(HttpHeaders.IF_MATCH, ifMatch);
        }
        if (payload != null) {
            request.content(payload);
        }
        return mvc.perform(request).andReturn();
    }

    private JsonNode node(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString();
    }

    private String code(MvcResult result) throws Exception {
        return node(result).get("code").stringValue();
    }

    private String id(MvcResult result) throws Exception {
        return node(result).get("id").stringValue();
    }
}
