package com.oakebase.accounting.internal.listener;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.internal.domain.StandardChart;
import com.oakebase.organization.api.event.OrganizationCreated;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Plan 18, C: a company gets its chart of accounts and current fiscal year with no setup step —
 * when it is created over HTTP, and through the start-up backfill for one that predates the
 * listener. Assertions read the tables with raw SQL, never through the code under test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("default chart of accounts")
class DefaultChartIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private DefaultChartListener listener;
    @Autowired
    private ApplicationEventPublisher events;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private String bearer;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void authenticate() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
    }

    private UUID createOrganizationOverHttp() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/organizations")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"%s","name":"New Co","fiscalYearStartMonth":7,"timezone":"Asia/Dhaka"}
                                """.formatted(unique("NEW"))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return UUID.fromString(json.readTree(result.getResponse().getContentAsString()).get("id").stringValue());
    }

    private List<String> rolesOf(UUID organization) {
        return jdbc.queryForList("SELECT role FROM accounting.account WHERE organization_id = ? AND role IS NOT NULL",
                String.class, organization);
    }

    private int accountCount(UUID organization) {
        return jdbc.queryForObject("SELECT count(*) FROM accounting.account WHERE organization_id = ?",
                Integer.class, organization);
    }

    @Test
    @DisplayName("creating an organization gives it the full chart, every role mapped, and the fiscal year it is in")
    void createdOrganizationGetsChartAndYear() throws Exception {
        UUID organization = createOrganizationOverHttp();

        assertThat(accountCount(organization)).isEqualTo(StandardChart.LINES.size());
        assertThat(rolesOf(organization)).containsExactlyInAnyOrderElementsOf(
                Arrays.stream(AccountRole.values()).map(Enum::name).toList());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM accounting.account
                WHERE organization_id = ? AND is_postable = false AND role IS NULL
                """, Integer.class, organization)).isEqualTo(7);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM accounting.account child
                JOIN accounting.account parent ON parent.id = child.parent_id
                WHERE child.organization_id = ? AND parent.organization_id = ?
                """, Integer.class, organization, organization)).isEqualTo(StandardChart.LINES.size() - 5);

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Dhaka"));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM accounting.fiscal_period p
                JOIN accounting.fiscal_year y ON y.id = p.fiscal_year_id
                WHERE y.organization_id = ? AND p.status = 'OPEN'
                """, Integer.class, organization)).isEqualTo(12);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM accounting.fiscal_year
                WHERE organization_id = ? AND starts_on <= ? AND ends_on >= ? AND starts_on = make_date(?, 7, 1)
                """, Integer.class, organization, today, today,
                today.getMonthValue() >= 7 ? today.getYear() : today.getYear() - 1)).isEqualTo(1);
    }

    @Test
    @DisplayName("a quick sale posts straight away in a company created a moment ago — no setup step")
    void firstSalePostsWithoutSetup() throws Exception {
        UUID organization = createOrganizationOverHttp();
        UUID branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ') RETURNING id
                """, UUID.class, organization, unique("BR"));
        UUID warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, 'Main') RETURNING id
                """, UUID.class, organization, unique("WH"));
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, unique("L"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), uom);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 100, 50.0000)
                """, warehouse, product);
        UUID customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Walk-in') RETURNING id
                """, UUID.class, organization, unique("CUST"));

        MvcResult sale = mvc.perform(post("/api/v1/sales-orders/quick-sale")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                                 "occurredAt":"%s",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":75.0000}],
                                 "amountPaidNow":375.0000,"paymentMethod":"CASH"}
                                """.formatted(organization, branch, warehouse, customer, Instant.now().minusSeconds(60),
                                product, uom)))
                .andReturn();
        assertThat(sale.getResponse().getStatus()).as(sale.getResponse().getContentAsString()).isEqualTo(201);

        // Posted against the chart the organization was given: the revenue sits on 4100, cash on 1110.
        assertThat(jdbc.queryForList("""
                SELECT a.code FROM accounting.journal_line l
                JOIN accounting.account a ON a.id = l.account_id
                WHERE a.organization_id = ? ORDER BY a.code
                """, String.class, organization)).contains("1110", "1200", "1300", "4100", "5100");
    }

    @Test
    @DisplayName("the chart commits with the organization or not at all — a failed commit leaves neither behind")
    void chartSharesTheOrganizationsTransaction() {
        String code = unique("RBK");
        UUID[] created = new UUID[1];
        int[] accountsBeforeCommit = new int[1];

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            created[0] = jdbc.queryForObject("""
                    INSERT INTO organization.organization (code, name) VALUES (?, 'Doomed Co') RETURNING id
                    """, UUID.class, code);
            events.publishEvent(new OrganizationCreated(created[0]));
            // Registered after the listener's, so it runs after the chart is built — then fails the
            // commit, the way any later BEFORE_COMMIT failure or a commit-time constraint would.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCommit(boolean readOnly) {
                    accountsBeforeCommit[0] = accountCount(created[0]);
                    throw new IllegalStateException("commit refused");
                }
            });
        })).hasMessage("commit refused");

        assertThat(accountsBeforeCommit[0]).as("the listener ran inside the transaction").isEqualTo(StandardChart.LINES.size());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM organization.organization WHERE code = ?",
                Integer.class, code)).isZero();
        assertThat(accountCount(created[0])).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.fiscal_year WHERE organization_id = ?",
                Integer.class, created[0])).isZero();
    }

    @Test
    @DisplayName("the backfill charts an organization that predates the listener, and leaves one with accounts alone")
    void backfill() {
        UUID bare = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Old Co') RETURNING id
                """, UUID.class, unique("OLD"));
        UUID handBuilt = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Own Chart Co') RETURNING id
                """, UUID.class, unique("OWN"));
        jdbc.update("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, '1000', 'Till', 'ASSET', 'DEBIT', 'CASH')
                """, handBuilt);
        UUID archived = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name, status) VALUES (?, 'Closed Co', 'ARCHIVED') RETURNING id
                """, UUID.class, unique("ARC"));

        listener.backfill();

        assertThat(accountCount(bare)).isEqualTo(StandardChart.LINES.size());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.fiscal_year WHERE organization_id = ?",
                Integer.class, bare)).isEqualTo(1);
        assertThat(accountCount(handBuilt)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.fiscal_year WHERE organization_id = ?",
                Integer.class, handBuilt)).isZero();
        assertThat(accountCount(archived)).isZero();

        // Idempotent (rule 14): running again adds nothing.
        listener.backfill();
        assertThat(accountCount(bare)).isEqualTo(StandardChart.LINES.size());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.fiscal_year WHERE organization_id = ?",
                Integer.class, bare)).isEqualTo(1);
    }

    @Test
    @DisplayName("the V3-seeded organization has its chart after start-up")
    void seededOrganizationWasBackfilled() {
        assertThat(rolesOf(TestIdentities.MAIN_ORGANIZATION)).hasSize(AccountRole.values().length);
    }
}
