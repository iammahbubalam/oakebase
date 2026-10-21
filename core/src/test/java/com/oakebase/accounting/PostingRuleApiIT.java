package com.oakebase.accounting;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.internal.service.AccountService;
import com.oakebase.accounting.internal.service.PostingRuleService;
import com.oakebase.accounting.internal.service.command.CreatePostingRuleCommand;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Posting rules over HTTP (core plan 43, X1): create, change, archive, the checks at save, who may see and change them,
 * and the "where would this post" question. Fixtures are raw SQL; two organizations are present throughout so that
 * nothing is proved by the other organization simply being empty.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("posting rules")
class PostingRuleApiIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private PostingRuleService ruleService;
    @Autowired
    private AccountService accountService;
    @Autowired
    private List<PrincipalResolver> resolvers;

    private UUID orgA;
    private UUID orgB;
    private UUID shop1;
    private UUID shop2;
    private UUID shopOfB;
    private UUID unitA;
    private UUID unitOfB;
    private UUID revenue;
    private UUID milkRevenue;
    private UUID gheeRevenue;
    private UUID cash;
    private UUID till;
    private UUID expense;
    private UUID receivable;
    private UUID revenueOfB;
    private final UUID milk = UUID.randomUUID();

    private String admin;
    private String adminOfB;
    private String reader;
    private String nobody;
    private String root;

    @BeforeEach
    void seed() {
        orgA = TestIdentities.organization(jdbc, "PRA");
        orgB = TestIdentities.organization(jdbc, "PRB");
        unitA = TestIdentities.orgUnit(jdbc, orgA, "U", null);
        unitOfB = TestIdentities.orgUnit(jdbc, orgB, "UB", null);
        shop1 = TestIdentities.location(jdbc, orgA, "S1", null, unitA, "STORE");
        shop2 = TestIdentities.location(jdbc, orgA, "S2", null, null, "STORE");
        shopOfB = TestIdentities.location(jdbc, orgB, "BS", null, unitOfB, "STORE");

        revenue = account(orgA, "4100", "INCOME", "CREDIT", "SALES_REVENUE");
        milkRevenue = account(orgA, "4110", "INCOME", "CREDIT", null);
        gheeRevenue = account(orgA, "4120", "INCOME", "CREDIT", null);
        cash = account(orgA, "1110", "ASSET", "DEBIT", "CASH");
        till = account(orgA, "1111", "ASSET", "DEBIT", null);
        expense = account(orgA, "5900", "EXPENSE", "DEBIT", null);
        receivable = account(orgA, "1200", "ASSET", "DEBIT", "AR_CONTROL");
        revenueOfB = account(orgB, "4100", "INCOME", "CREDIT", "SALES_REVENUE");

        root = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        admin = bearerFor(orgA, "ACCOUNTING.READ", "ACCOUNTING.MANAGE_ACCOUNTS");
        adminOfB = bearerFor(orgB, "ACCOUNTING.READ", "ACCOUNTING.MANAGE_ACCOUNTS");
        reader = bearerFor(orgA, "ACCOUNTING.READ");
        nobody = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.account(jdbc, "nobody", orgA));
    }

    private UUID account(UUID organization, String code, String type, String normal, String role) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, "Account " + code, type, normal, role);
    }

    private String bearerFor(UUID organization, String... permissions) {
        UUID user = TestIdentities.account(jdbc, "pr", organization);
        UUID role = TestIdentities.role(jdbc, "PRROLE", "Rules role", organization, permissions);
        TestIdentities.assign(jdbc, user, role, "ORGANIZATION", organization);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, user);
    }

    // ------------------------------------------------------------------ creating

    @Test
    @DisplayName("a rule is created with its conditions, normalised, an ETag, a Location and an audit entry")
    void createsARule() throws Exception {
        MvcResult created = create(admin, "INVENTORY_LOSS", expense, "\"productCategoryId\":\"" + milk + "\",\"reasonCode\":\"theft\"");

        assertThat(created.getResponse().getStatus()).as(body(created)).isEqualTo(201);
        JsonNode rule = node(created);
        assertThat(rule.get("role").stringValue()).isEqualTo("INVENTORY_LOSS");
        assertThat(rule.get("organizationId").stringValue()).isEqualTo(orgA.toString());
        assertThat(rule.get("productCategoryId").stringValue()).isEqualTo(milk.toString());
        assertThat(rule.get("reasonCode").stringValue()).as("normalised to upper case").isEqualTo("THEFT");
        assertThat(rule.get("locationId").isNull() || rule.get("locationId") == null).isTrue();
        assertThat(rule.get("accountId").stringValue()).isEqualTo(expense.toString());
        assertThat(rule.get("status").stringValue()).isEqualTo("ACTIVE");
        assertThat(created.getResponse().getHeader("ETag")).isNotBlank();
        assertThat(created.getResponse().getHeader("Location")).endsWith("/api/v1/posting-rules/" + rule.get("id").stringValue());
        assertThat(jdbc.queryForObject("SELECT organization_id FROM accounting.posting_rule WHERE id = ?::uuid", UUID.class,
                rule.get("id").stringValue())).isEqualTo(orgA);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log WHERE action = 'ACCOUNTING.POSTING_RULE_CREATED' AND entity_id = ?::uuid
                """, Integer.class, rule.get("id").stringValue())).isEqualTo(1);
    }

    @Test
    @DisplayName("a rule needs a condition, a role that takes rules, and an account that suits the role")
    void checksAtSave() throws Exception {
        MvcResult control = create(admin, "AR_CONTROL", receivable, "\"locationId\":\"" + shop1 + "\"");
        MvcResult none = create(admin, "SALES_REVENUE", milkRevenue, "");
        MvcResult wrongType = create(admin, "SALES_REVENUE", cash, "\"locationId\":\"" + shop1 + "\"");
        MvcResult expenseForRevenue = create(admin, "SALES_REVENUE", expense, "\"locationId\":\"" + shop1 + "\"");
        MvcResult controlAccount = create(admin, "CASH", receivable, "\"locationId\":\"" + shop1 + "\"");

        assertThat(code(control)).isEqualTo("ACCOUNTING.POSTING_RULE_ROLE_NOT_RULEABLE");
        assertThat(code(none)).isEqualTo("ACCOUNTING.POSTING_RULE_NEEDS_CONDITION");
        for (MvcResult refused : new MvcResult[]{wrongType, expenseForRevenue, controlAccount}) {
            assertThat(code(refused)).isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE");
        }
        for (MvcResult refused : new MvcResult[]{control, none, wrongType, expenseForRevenue, controlAccount}) {
            assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(422);
        }
        assertThat(rulesIn(orgA)).isZero();
    }

    @Test
    @DisplayName("a condition the role's postings never ask about is refused with 422 and the usable ones are named (audit finding)")
    void conditionNotApplicable() throws Exception {
        MvcResult paymentOnRevenue = create(admin, "SALES_REVENUE", milkRevenue, "\"paymentMethod\":\"CASH\"");
        MvcResult categoryOnCash = create(admin, "CASH", till, "\"productCategoryId\":\"" + milk + "\"");

        for (MvcResult refused : new MvcResult[]{paymentOnRevenue, categoryOnCash}) {
            assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(422);
            assertThat(code(refused)).isEqualTo("ACCOUNTING.POSTING_RULE_CONDITION_NOT_APPLICABLE");
        }
        assertThat(node(paymentOnRevenue).get("message").stringValue()).contains("payment").contains("category");
        assertThat(rulesIn(orgA)).isZero();
    }

    @Test
    @DisplayName("an archived account, a heading and a missing field are refused")
    void moreChecks() throws Exception {
        UUID archived = account(orgA, "4190", "INCOME", "CREDIT", null);
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", archived);
        UUID heading = account(orgA, "4000", "INCOME", "CREDIT", null);
        jdbc.update("UPDATE accounting.account SET is_postable = false WHERE id = ?", heading);

        assertThat(code(create(admin, "SALES_REVENUE", archived, "\"locationId\":\"" + shop1 + "\"")))
                .isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE");
        assertThat(code(create(admin, "SALES_REVENUE", heading, "\"locationId\":\"" + shop1 + "\"")))
                .isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE");
        MvcResult missing = send(HttpMethod.POST, admin, "/api/v1/posting-rules",
                "{\"organizationId\":\"" + orgA + "\",\"locationId\":\"" + shop1 + "\"}", null, UUID.randomUUID().toString());
        assertThat(missing.getResponse().getStatus()).isEqualTo(400);
        assertThat(rulesIn(orgA)).isZero();
    }

    @Test
    @DisplayName("another organization's account and a missing account are refused alike; so are a foreign or invented location and org unit")
    void otherOrganizationsThingsAreRefused() throws Exception {
        MvcResult foreignAccount = create(admin, "SALES_REVENUE", revenueOfB, "\"locationId\":\"" + shop1 + "\"");
        MvcResult missingAccount = create(admin, "SALES_REVENUE", UUID.randomUUID(), "\"locationId\":\"" + shop1 + "\"");
        MvcResult foreignLocation = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shopOfB + "\"");
        MvcResult inventedLocation = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + UUID.randomUUID() + "\"");
        MvcResult foreignUnit = create(admin, "SALES_REVENUE", milkRevenue, "\"orgUnitId\":\"" + unitOfB + "\"");
        MvcResult inventedUnit = create(admin, "SALES_REVENUE", milkRevenue, "\"orgUnitId\":\"" + UUID.randomUUID() + "\"");

        assertThat(code(foreignAccount)).isEqualTo(code(missingAccount)).isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE");
        assertThat(foreignAccount.getResponse().getStatus()).isEqualTo(missingAccount.getResponse().getStatus());
        assertThat(node(foreignAccount).get("message").stringValue()).doesNotContain("4100").doesNotContain("another organization");
        assertThat(code(foreignLocation)).isEqualTo(code(inventedLocation)).isEqualTo("ACCOUNTING.LOCATION_NOT_FOUND");
        assertThat(code(foreignUnit)).isEqualTo(code(inventedUnit)).isEqualTo("ACCOUNTING.ORG_UNIT_NOT_FOUND");
        assertThat(rulesIn(orgA) + rulesIn(orgB)).isZero();
    }

    @Test
    @DisplayName("two active rules with the same conditions are refused; a different condition, role or organization is fine")
    void duplicates() throws Exception {
        assertThat(create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\"").getResponse().getStatus()).isEqualTo(201);

        MvcResult first = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop2 + "\"");
        MvcResult same = create(admin, "SALES_REVENUE", gheeRevenue, "\"locationId\":\"" + shop2 + "\"");
        assertThat(same.getResponse().getStatus()).as(body(same)).isEqualTo(409);
        assertThat(code(same)).isEqualTo("ACCOUNTING.POSTING_RULE_DUPLICATE");
        assertThat(node(same).get("message").stringValue()).as("names the rule that is already there").contains(id(first));
        jdbc.update("DELETE FROM accounting.posting_rule WHERE id = ?::uuid", id(first));

        assertThat(create(admin, "SALES_REVENUE", gheeRevenue, "\"locationId\":\"" + shop2 + "\"").getResponse().getStatus()).isEqualTo(201);
        assertThat(create(admin, "SALES_REVENUE", gheeRevenue, "\"locationId\":\"" + shop1 + "\",\"productCategoryId\":\"" + milk + "\"")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(create(admin, "CASH", till, "\"locationId\":\"" + shop1 + "\"").getResponse().getStatus()).isEqualTo(201);
        assertThat(create(adminOfB, "SALES_REVENUE", revenueOfB, "\"locationId\":\"" + shopOfB + "\"").getResponse().getStatus())
                .isEqualTo(201);
    }

    @Test
    @DisplayName("eight concurrent creates of the same rule: exactly one wins, the rest are told it is a duplicate")
    void duplicateRace() throws Exception {
        List<MvcResult> results = race(8, () -> create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));

        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 201)).hasSize(1);
        for (MvcResult loser : results.stream().filter(r -> r.getResponse().getStatus() != 201).toList()) {
            assertThat(loser.getResponse().getStatus()).as(body(loser)).isEqualTo(409);
            assertThat(code(loser)).isEqualTo("ACCOUNTING.POSTING_RULE_DUPLICATE");
        }
        assertThat(rulesIn(orgA)).isEqualTo(1);
    }

    @Test
    @DisplayName("a retried create with the same Idempotency-Key returns the first answer and creates nothing more")
    void idempotentCreate() throws Exception {
        String key = UUID.randomUUID().toString();
        String payload = createBody("SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\"");

        MvcResult first = send(HttpMethod.POST, admin, "/api/v1/posting-rules", payload, null, key);
        MvcResult replay = send(HttpMethod.POST, admin, "/api/v1/posting-rules", payload, null, key);

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(node(replay).get("id").stringValue()).isEqualTo(node(first).get("id").stringValue());
        assertThat(rulesIn(orgA)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ reading

    @Test
    @DisplayName("rules are listed and fetched by id, filtered by role and status, and paged")
    void listsAndFetches() throws Exception {
        String r1 = id(create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));
        String r2 = id(create(admin, "SALES_REVENUE", gheeRevenue, "\"locationId\":\"" + shop2 + "\""));
        String r3 = id(create(admin, "CASH", till, "\"locationId\":\"" + shop1 + "\""));
        send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + r2 + "/archive", null, null, null);

        JsonNode all = node(send(HttpMethod.GET, reader, "/api/v1/posting-rules?organizationId=" + orgA, null, null, null)).get("items");
        JsonNode revenueOnly = node(send(HttpMethod.GET, reader, "/api/v1/posting-rules?organizationId=" + orgA + "&role=SALES_REVENUE",
                null, null, null)).get("items");
        JsonNode archived = node(send(HttpMethod.GET, reader, "/api/v1/posting-rules?organizationId=" + orgA + "&status=ARCHIVED",
                null, null, null)).get("items");
        JsonNode firstPage = node(send(HttpMethod.GET, reader, "/api/v1/posting-rules?organizationId=" + orgA + "&limit=2", null, null, null));

        assertThat(ids(all)).containsExactly(r1, r2, r3);
        assertThat(ids(revenueOnly)).containsExactly(r1, r2);
        assertThat(ids(archived)).containsExactly(r2);
        assertThat(ids(firstPage.get("items"))).containsExactly(r1, r2);
        String next = firstPage.get("nextCursor").stringValue();
        assertThat(ids(node(send(HttpMethod.GET, reader, "/api/v1/posting-rules?organizationId=" + orgA + "&limit=2&cursor=" + next,
                null, null, null)).get("items"))).containsExactly(r3);
        MvcResult fetched = send(HttpMethod.GET, reader, "/api/v1/posting-rules/" + r1, null, null, null);
        assertThat(fetched.getResponse().getStatus()).isEqualTo(200);
        assertThat(fetched.getResponse().getHeader("ETag")).isNotBlank();
    }

    @Test
    @DisplayName("without ACCOUNTING.READ a list is empty and a rule is not found; the other organization's administrator sees and changes nothing here")
    void whoMaySee() throws Exception {
        String rule = id(create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));
        String ghost = UUID.randomUUID().toString();

        for (String stranger : new String[]{nobody, adminOfB}) {
            JsonNode list = node(send(HttpMethod.GET, stranger, "/api/v1/posting-rules?organizationId=" + orgA, null, null, null));
            assertThat(list.get("items")).isEmpty();
            MvcResult real = send(HttpMethod.GET, stranger, "/api/v1/posting-rules/" + rule, null, null, null);
            MvcResult invented = send(HttpMethod.GET, stranger, "/api/v1/posting-rules/" + ghost, null, null, null);
            assertThat(real.getResponse().getStatus()).isEqualTo(404);
            assertThat(code(real)).isEqualTo(code(invented)).isEqualTo("ACCOUNTING.POSTING_RULE_NOT_FOUND");

            assertThat(send(HttpMethod.POST, stranger, "/api/v1/posting-rules/" + rule + "/archive", null, null, null)
                    .getResponse().getStatus()).as("archive").isEqualTo(404);
            assertThat(send(HttpMethod.PUT, stranger, "/api/v1/posting-rules/" + rule, "{\"accountId\":\"" + gheeRevenue + "\"}",
                    "\"0\"", null).getResponse().getStatus()).as("change").isEqualTo(404);
        }
        assertThat(jdbc.queryForObject("SELECT status FROM accounting.posting_rule WHERE id = ?::uuid", String.class, rule))
                .isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("seeing is not changing: a reader gets 403 on create, change, archive and activate")
    void readerCannotChange() throws Exception {
        String rule = id(create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));

        assertThat(create(reader, "SALES_REVENUE", gheeRevenue, "\"locationId\":\"" + shop2 + "\"").getResponse().getStatus()).isEqualTo(403);
        assertThat(send(HttpMethod.PUT, reader, "/api/v1/posting-rules/" + rule, "{\"accountId\":\"" + gheeRevenue + "\"}", "\"0\"", null)
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(send(HttpMethod.POST, reader, "/api/v1/posting-rules/" + rule + "/archive", null, null, null)
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(send(HttpMethod.POST, reader, "/api/v1/posting-rules/" + rule + "/activate", null, null, null)
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(send(HttpMethod.POST, adminOfB, "/api/v1/posting-rules",
                createBody(orgA, "SALES_REVENUE", gheeRevenue, "\"locationId\":\"" + shop2 + "\""), null, UUID.randomUUID().toString())
                .getResponse().getStatus()).as("an administrator of B holds nothing at A").isEqualTo(403);
    }

    // ------------------------------------------------------------------ changing

    @Test
    @DisplayName("the account is changed with the version it was built from: stale is 412, missing 428, current wins; the change is audited with before and after")
    void changesTheAccount() throws Exception {
        MvcResult created = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\"");
        String rule = id(created);
        String etag = created.getResponse().getHeader("ETag");
        String body = "{\"accountId\":\"" + gheeRevenue + "\"}";

        MvcResult changed = send(HttpMethod.PUT, admin, "/api/v1/posting-rules/" + rule, body, etag, null);
        MvcResult stale = send(HttpMethod.PUT, admin, "/api/v1/posting-rules/" + rule, "{\"accountId\":\"" + milkRevenue + "\"}", etag, null);
        MvcResult missing = send(HttpMethod.PUT, admin, "/api/v1/posting-rules/" + rule, body, null, null);

        assertThat(changed.getResponse().getStatus()).as(body(changed)).isEqualTo(200);
        assertThat(node(changed).get("accountId").stringValue()).isEqualTo(gheeRevenue.toString());
        assertThat(changed.getResponse().getHeader("ETag")).isNotEqualTo(etag);
        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(missing.getResponse().getStatus()).isEqualTo(428);
        assertThat(jdbc.queryForMap("""
                SELECT after_state ->> 'accountId' AS now, after_state ->> 'accountIdBefore' AS before
                FROM platform.audit_log WHERE action = 'ACCOUNTING.POSTING_RULE_CHANGED' AND entity_id = ?::uuid
                """, rule)).containsEntry("now", gheeRevenue.toString()).containsEntry("before", milkRevenue.toString());
    }

    @Test
    @DisplayName("the new account must suit the role, and only the account can change - a role or condition in the body is refused outright")
    void changeChecksTheAccount() throws Exception {
        MvcResult created = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\"");
        String rule = id(created);
        String etag = created.getResponse().getHeader("ETag");

        MvcResult unsuitable = send(HttpMethod.PUT, admin, "/api/v1/posting-rules/" + rule, "{\"accountId\":\"" + cash + "\"}", etag, null);
        MvcResult foreign = send(HttpMethod.PUT, admin, "/api/v1/posting-rules/" + rule, "{\"accountId\":\"" + revenueOfB + "\"}", etag, null);
        MvcResult extraFields = send(HttpMethod.PUT, admin, "/api/v1/posting-rules/" + rule,
                "{\"accountId\":\"" + gheeRevenue + "\",\"role\":\"CASH\",\"locationId\":\"" + shop2 + "\"}", etag, null);

        assertThat(code(unsuitable)).isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE");
        assertThat(code(foreign)).isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE");
        assertThat(extraFields.getResponse().getStatus()).as(body(extraFields)).isEqualTo(400);
        assertThat(jdbc.queryForMap("SELECT role, location_id, account_id FROM accounting.posting_rule WHERE id = ?::uuid", rule))
                .containsEntry("role", "SALES_REVENUE").containsEntry("location_id", shop1)
                .containsEntry("account_id", milkRevenue);
    }

    // ------------------------------------------------------------------ archiving

    @Test
    @DisplayName("a rule is archived and brought back; neither can be done twice; an archived rule cannot be repointed")
    void archiveAndActivate() throws Exception {
        MvcResult created = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\"");
        String rule = id(created);

        MvcResult archived = send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + rule + "/archive", null, null, null);
        MvcResult archivedAgain = send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + rule + "/archive", null, null, null);
        MvcResult repoint = send(HttpMethod.PUT, admin, "/api/v1/posting-rules/" + rule, "{\"accountId\":\"" + gheeRevenue + "\"}",
                archived.getResponse().getHeader("ETag"), null);
        MvcResult activated = send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + rule + "/activate", null, null, null);
        MvcResult activatedAgain = send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + rule + "/activate", null, null, null);

        assertThat(node(archived).get("status").stringValue()).isEqualTo("ARCHIVED");
        assertThat(code(archivedAgain)).isEqualTo("COMMON.ALREADY_ARCHIVED");
        assertThat(code(repoint)).isEqualTo("COMMON.ARCHIVED");
        assertThat(node(activated).get("status").stringValue()).isEqualTo("ACTIVE");
        assertThat(code(activatedAgain)).isEqualTo("COMMON.ALREADY_ACTIVE");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log WHERE entity_id = ?::uuid AND action IN
                ('ACCOUNTING.POSTING_RULE_ARCHIVED', 'ACCOUNTING.POSTING_RULE_ACTIVATED')
                """, Integer.class, rule)).isEqualTo(2);
    }

    @Test
    @DisplayName("an archived rule cannot come back if an active one now sets the same conditions, or if its account is no longer suitable")
    void activationIsRechecked() throws Exception {
        String old = id(create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));
        send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + old + "/archive", null, null, null);
        String replacement = id(create(admin, "SALES_REVENUE", gheeRevenue, "\"locationId\":\"" + shop1 + "\""));

        MvcResult clash = send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + old + "/activate", null, null, null);
        assertThat(clash.getResponse().getStatus()).as(body(clash)).isEqualTo(409);
        assertThat(code(clash)).isEqualTo("ACCOUNTING.POSTING_RULE_DUPLICATE");

        send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + replacement + "/archive", null, null, null);
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", milkRevenue);
        MvcResult stale = send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + old + "/activate", null, null, null);
        assertThat(code(stale)).isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE");
        assertThat(jdbc.queryForObject("SELECT status FROM accounting.posting_rule WHERE id = ?::uuid", String.class, old))
                .isEqualTo("ARCHIVED");
    }

    @Test
    @DisplayName("an account an active rule sends postings to cannot be archived or made a heading until the rule is repointed or archived")
    void accountsInUseByARuleAreProtected() throws Exception {
        String rule = id(create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));
        MvcResult loaded = send(HttpMethod.GET, root, "/api/v1/accounts/" + milkRevenue, null, null, null);
        String etag = loaded.getResponse().getHeader("ETag");

        MvcResult archive = send(HttpMethod.POST, root, "/api/v1/accounts/" + milkRevenue + "/archive", null, null, null);
        MvcResult heading = send(HttpMethod.PUT, root, "/api/v1/accounts/" + milkRevenue,
                "{\"name\":\"Milk\",\"postable\":false}", etag, null);

        assertThat(archive.getResponse().getStatus()).as(body(archive)).isEqualTo(409);
        assertThat(code(archive)).isEqualTo("ACCOUNTING.ACCOUNT_IN_USE");
        assertThat(code(heading)).isEqualTo("ACCOUNTING.ACCOUNT_IN_USE");

        send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + rule + "/archive", null, null, null);
        assertThat(send(HttpMethod.POST, root, "/api/v1/accounts/" + milkRevenue + "/archive", null, null, null)
                .getResponse().getStatus()).as("free once the rule is archived").isEqualTo(200);
    }

    // ------------------------------------------------------------------ audit round: what the first version missed

    @Test
    @DisplayName("the list shows only this organization's rules, whoever asks - B's rule never appears in A's list or the reverse")
    void listIsOrganizationScoped() throws Exception {
        String inA = id(create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));
        String inB = id(create(adminOfB, "SALES_REVENUE", revenueOfB, "\"locationId\":\"" + shopOfB + "\""));

        assertThat(ids(node(send(HttpMethod.GET, admin, "/api/v1/posting-rules?organizationId=" + orgA, null, null, null)).get("items")))
                .containsExactly(inA);
        assertThat(ids(node(send(HttpMethod.GET, adminOfB, "/api/v1/posting-rules?organizationId=" + orgB, null, null, null)).get("items")))
                .containsExactly(inB);
        assertThat(ids(node(send(HttpMethod.GET, root, "/api/v1/posting-rules?organizationId=" + orgA, null, null, null)).get("items")))
                .as("even a super admin asking about A is told about A").containsExactly(inA);
        assertThat(node(send(HttpMethod.GET, adminOfB, "/api/v1/posting-rules?organizationId=" + orgA, null, null, null)).get("items"))
                .isEmpty();
    }

    @Test
    @DisplayName("an archived location and the system transit location cannot be named by a rule")
    void unusableLocationsAreRefused() throws Exception {
        UUID archivedShop = TestIdentities.location(jdbc, orgA, "AR", null, null, "STORE");
        jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", archivedShop);
        UUID transit = TestIdentities.transitLocation(jdbc, orgA);

        MvcResult archived = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + archivedShop + "\"");
        MvcResult system = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + transit + "\"");

        assertThat(code(archived)).isEqualTo("ACCOUNTING.LOCATION_NOT_FOUND");
        assertThat(code(system)).isEqualTo("ACCOUNTING.LOCATION_NOT_FOUND");
        assertThat(rulesIn(orgA)).isZero();
    }

    @Test
    @DisplayName("saying the account it already has is not a change: same version, nothing audited")
    void sameAccountIsANoOp() throws Exception {
        MvcResult created = create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\"");
        String rule = id(created);
        String etag = created.getResponse().getHeader("ETag");

        MvcResult again = send(HttpMethod.PUT, admin, "/api/v1/posting-rules/" + rule, "{\"accountId\":\"" + milkRevenue + "\"}", etag, null);

        assertThat(again.getResponse().getStatus()).as(body(again)).isEqualTo(200);
        assertThat(again.getResponse().getHeader("ETag")).isEqualTo(etag);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform.audit_log WHERE action = 'ACCOUNTING.POSTING_RULE_CHANGED' AND entity_id = ?::uuid",
                Integer.class, rule)).isZero();
    }

    @Test
    @DisplayName("activating a rule that is already active says so, even if its account has since gone bad")
    void alreadyActiveComesFirst() throws Exception {
        String rule = id(create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));
        jdbc.update("UPDATE accounting.account SET is_postable = false WHERE id = ?", milkRevenue);

        MvcResult activate = send(HttpMethod.POST, admin, "/api/v1/posting-rules/" + rule + "/activate", null, null, null);

        assertThat(activate.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(activate)).isEqualTo("COMMON.ALREADY_ACTIVE");
    }

    @Test
    @DisplayName("giving an account a control role is refused while an active rule sends postings to it - it would become system-only under the rule")
    void controlRoleOnARuleDestinationIsRefused() throws Exception {
        create(admin, "CASH", till, "\"locationId\":\"" + shop1 + "\"");
        String etag = send(HttpMethod.GET, root, "/api/v1/accounts/" + till, null, null, null).getResponse().getHeader("ETag");

        MvcResult refused = send(HttpMethod.PUT, root, "/api/v1/accounts/" + till,
                "{\"name\":\"Till\",\"postable\":true,\"role\":\"VAT_INPUT\"}", etag, null);

        assertThat(refused.getResponse().getStatus()).as(body(refused)).isEqualTo(409);
        assertThat(code(refused)).isEqualTo("ACCOUNTING.ACCOUNT_IN_USE");
        assertThat(jdbc.queryForMap("SELECT role, posting_restriction FROM accounting.account WHERE id = ?", till))
                .containsEntry("role", null).containsEntry("posting_restriction", "ANY");
    }

    // ------------------------------------------------------------------ a rule and its account cannot part ways under our feet

    @Test
    @DisplayName("an account cannot be archived while a rule for it is being saved: the archive waits, then sees the rule and is refused")
    void archiveWaitsForARuleBeingSaved() throws Exception {
        CurrentUser actor = rootUser();
        CountDownLatch saved = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> creator = pool.submit(() -> {
                SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor, null, List.of()));
                new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    ruleService.create(new CreatePostingRuleCommand(orgA, AccountRole.SALES_REVENUE, PostingContext.at(shop1), milkRevenue));
                    saved.countDown();
                    awaitQuietly(release);
                });
            });
            assertThat(saved.await(20, TimeUnit.SECONDS)).isTrue();
            Future<MvcResult> archiver = pool.submit(() -> send(HttpMethod.POST, root,
                    "/api/v1/accounts/" + milkRevenue + "/archive", null, null, null));

            Thread.sleep(800);
            assertThat(archiver.isDone()).as("the archive is waiting for the rule being saved").isFalse();
            release.countDown();
            creator.get(20, TimeUnit.SECONDS);
            MvcResult archived = archiver.get(20, TimeUnit.SECONDS);

            assertThat(archived.getResponse().getStatus()).as(body(archived)).isEqualTo(409);
            assertThat(code(archived)).isEqualTo("ACCOUNTING.ACCOUNT_IN_USE");
            assertThat(jdbc.queryForObject("SELECT status FROM accounting.account WHERE id = ?", String.class, milkRevenue)).isEqualTo("ACTIVE");
            assertThat(rulesIn(orgA)).isEqualTo(1);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("a rule cannot be saved for an account that is being archived: it waits, then sees the account gone and is refused")
    void ruleWaitsForAnAccountBeingArchived() throws Exception {
        CurrentUser actor = rootUser();
        CountDownLatch archived = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> archiver = pool.submit(() -> {
                SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor, null, List.of()));
                new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    accountService.archive(milkRevenue);
                    archived.countDown();
                    awaitQuietly(release);
                });
            });
            assertThat(archived.await(20, TimeUnit.SECONDS)).isTrue();
            Future<MvcResult> creator = pool.submit(() -> create(admin, "SALES_REVENUE", milkRevenue, "\"locationId\":\"" + shop1 + "\""));

            Thread.sleep(800);
            assertThat(creator.isDone()).as("the create is waiting for the archive to finish").isFalse();
            release.countDown();
            archiver.get(20, TimeUnit.SECONDS);
            MvcResult result = creator.get(20, TimeUnit.SECONDS);

            assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(422);
            assertThat(code(result)).isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE");
            assertThat(rulesIn(orgA)).isZero();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private CurrentUser rootUser() {
        return resolvers.stream().filter(r -> r.type() == PrincipalType.STAFF).findFirst().orElseThrow()
                .resolve(TestIdentities.superAdmin(jdbc)).orElseThrow();
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ where would this post

    @Test
    @DisplayName("the resolve endpoint says where a posting would go and which rule says so - the default when none does")
    void resolveEndpoint() throws Exception {
        String rule = id(create(admin, "SALES_REVENUE", milkRevenue, "\"productCategoryId\":\"" + milk + "\""));
        String base = "/api/v1/posting/resolve?organizationId=" + orgA + "&role=SALES_REVENUE";

        JsonNode byRule = node(send(HttpMethod.GET, reader, base + "&productCategoryId=" + milk, null, null, null));
        JsonNode byDefault = node(send(HttpMethod.GET, reader, base, null, null, null));

        assertThat(byRule.get("ruleId").stringValue()).isEqualTo(rule);
        assertThat(byRule.get("accountId").stringValue()).isEqualTo(milkRevenue.toString());
        assertThat(byRule.get("accountCode").stringValue()).isEqualTo("4110");
        assertThat(byRule.get("explanation").stringValue()).contains("category = " + milk);
        assertThat(byDefault.get("accountId").stringValue()).isEqualTo(revenue.toString());
        assertThat(byDefault.get("ruleId") == null || byDefault.get("ruleId").isNull()).isTrue();
        assertThat(byDefault.get("explanation").stringValue()).contains("no posting rule fits");
    }

    @Test
    @DisplayName("resolve needs ACCOUNTING.READ in that organization, names an unmapped role, and refuses a role that does not exist")
    void resolveChecks() throws Exception {
        String base = "/api/v1/posting/resolve?organizationId=" + orgA;

        assertThat(send(HttpMethod.GET, nobody, base + "&role=SALES_REVENUE", null, null, null).getResponse().getStatus()).isEqualTo(403);
        assertThat(send(HttpMethod.GET, adminOfB, base + "&role=SALES_REVENUE", null, null, null).getResponse().getStatus()).isEqualTo(403);
        MvcResult unmapped = send(HttpMethod.GET, reader, base + "&role=COGS", null, null, null);
        assertThat(unmapped.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(unmapped)).isEqualTo("ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED");
        assertThat(send(HttpMethod.GET, reader, base + "&role=NOT_A_ROLE", null, null, null).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("another organization's rule never answers a question about this one")
    void resolveIsOrganizationScoped() throws Exception {
        create(adminOfB, "SALES_REVENUE", revenueOfB, "\"productCategoryId\":\"" + milk + "\"");

        JsonNode inA = node(send(HttpMethod.GET, reader, "/api/v1/posting/resolve?organizationId=" + orgA
                + "&role=SALES_REVENUE&productCategoryId=" + milk, null, null, null));

        assertThat(inA.get("accountId").stringValue()).isEqualTo(revenue.toString());
        assertThat(inA.get("ruleId") == null || inA.get("ruleId").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ helpers

    private int rulesIn(UUID organization) {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.posting_rule WHERE organization_id = ?", Integer.class, organization);
    }

    private String createBody(UUID organization, String role, UUID account, String conditions) {
        return "{\"organizationId\":\"" + organization + "\",\"role\":\"" + role + "\",\"accountId\":\"" + account + "\""
                + (conditions.isEmpty() ? "" : "," + conditions) + "}";
    }

    private String createBody(String role, UUID account, String conditions) {
        return createBody(orgA, role, account, conditions);
    }

    private MvcResult create(String bearer, String role, UUID account, String conditions) throws Exception {
        UUID organization = bearer.equals(adminOfB) ? orgB : orgA;
        return send(HttpMethod.POST, bearer, "/api/v1/posting-rules", createBody(organization, role, account, conditions), null,
                UUID.randomUUID().toString());
    }

    private <T> List<T> race(int count, java.util.concurrent.Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }
            ready.await();
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private MvcResult send(HttpMethod method, String bearer, String path, String payload, String ifMatch, String idempotencyKey)
            throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path)
                .header(HttpHeaders.AUTHORIZATION, bearer).contentType(MediaType.APPLICATION_JSON);
        if (ifMatch != null) {
            request.header(HttpHeaders.IF_MATCH, ifMatch);
        }
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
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

    private static List<String> ids(JsonNode items) {
        List<String> ids = new ArrayList<>();
        items.forEach(item -> ids.add(item.get("id").stringValue()));
        return ids;
    }
}
