package com.oakebase.sales;

import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.sales.internal.service.SalesOrderService;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Measured, not assumed (guide §6.2, DoD §5): a document list reached through an org-unit grant costs the same
 * statements for 3 orders as for 30. The reach is one query for the page (core plan 25) - not one authorization
 * check per row - and the page's labels are batched.
 */
@DisplayName("sales list query counts")
class SalesListQueryCountIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private SalesOrderService orders;
    @Autowired
    private EntityManagerFactory entityManagerFactory;
    @Autowired
    private List<PrincipalResolver> resolvers;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    /** A company with {@code count} confirmed-looking orders spread over two locations that one org unit runs. */
    private record Company(UUID organization, UUID unit) {
    }

    private Company companyWithOrders(int count) {
        UUID organization = TestIdentities.organization(jdbc, "SQC");
        UUID unit = TestIdentities.orgUnit(jdbc, organization, "U", null);
        UUID first = TestIdentities.location(jdbc, organization, "L1", null, unit, "STORE", "SELL", "HOLD_STOCK");
        UUID second = TestIdentities.location(jdbc, organization, "L2", first, null, "STORE", "SELL", "HOLD_STOCK");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, UniqueCode.of("MILK"), uom);
        UUID customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop') RETURNING id
                """, UUID.class, organization, UniqueCode.of("CUST"));
        for (int i = 0; i < count; i++) {
            UUID order = jdbc.queryForObject("""
                    INSERT INTO sales.sales_order
                        (organization_id, location_id, org_unit_id, customer_id, order_no, occurred_at)
                    VALUES (?, ?, ?, ?, ?, now()) RETURNING id
                    """, UUID.class, organization, i % 2 == 0 ? first : second, unit, customer, UniqueCode.of("SO"));
            jdbc.update("""
                    INSERT INTO sales.sales_order_line
                        (sales_order_id, line_no, product_id, uom_id, ordered_quantity, entered_quantity)
                    VALUES (?, 1, ?, ?, 1, 1)""", order, product, uom);
        }
        return new Company(organization, unit);
    }

    private void authenticateAtOrgUnit(Company company) {
        UUID account = TestIdentities.account(jdbc, "qc", company.organization());
        UUID role = TestIdentities.role(jdbc, "QC", "Reader", company.organization(), "SALES.READ");
        TestIdentities.assign(jdbc, account, role, "ORG_UNIT", company.unit());
        CurrentUser user = resolvers.stream().filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow().resolve(account).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @Test
    @DisplayName("an org-unit reader pays the same statements for 3 orders as for 30")
    void listCostIsFlat() {
        Company small = companyWithOrders(3);
        Company big = companyWithOrders(30);

        authenticateAtOrgUnit(small);
        var few = StatementCount.of(entityManagerFactory,
                () -> orders.listFor(small.organization(), null, null, null, null, null, null, 100));
        authenticateAtOrgUnit(big);
        var many = StatementCount.of(entityManagerFactory,
                () -> orders.listFor(big.organization(), null, null, null, null, null, null, 100));

        assertThat(few.result().items()).hasSize(3);
        assertThat(many.result().items()).hasSize(30);
        assertThat(many.statements()).as("statements for 30 orders vs 3").isEqualTo(few.statements());
    }

    @Test
    @DisplayName("narrowing by org unit adds no per-row statements either")
    void orgUnitFilterIsFlat() {
        Company small = companyWithOrders(3);
        Company big = companyWithOrders(30);

        authenticateAtOrgUnit(small);
        var few = StatementCount.of(entityManagerFactory,
                () -> orders.listFor(small.organization(), null, small.unit(), null, null, null, null, 100));
        authenticateAtOrgUnit(big);
        var many = StatementCount.of(entityManagerFactory,
                () -> orders.listFor(big.organization(), null, big.unit(), null, null, null, null, 100));

        assertThat(few.result().items()).hasSize(3);
        assertThat(many.result().items()).hasSize(30);
        assertThat(many.statements()).isEqualTo(few.statements());
    }
}
