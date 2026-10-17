package com.oakebase.sales;

import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.sales.internal.service.DemandService;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Core plan 30, measured not assumed: reading a day's demand must not cost more as the company grows. Three standing orders
 * due at one place against twenty-five, plus orders - the number of statements Hibernate issues is the same.
 * (The availability lookup is plain JDBC and is one statement per place by construction; this counter does not see it.)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@DisplayName("next-day demand query counts")
class DemandQueryCountIT extends AbstractIntegrationTest {

    private static final LocalDate DAY = LocalDate.of(2030, 1, 7);   // a Monday

    @Autowired
    private DemandService demand;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManagerFactory entityManagerFactory;
    @Autowired
    private List<PrincipalResolver> resolvers;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private UUID company(int standingOrders, int orders) {
        UUID organization = TestIdentities.organization(jdbc, "DQ");
        UUID shop = TestIdentities.location(jdbc, organization, "S", null, null, "STORE", "SELL", "HOLD_STOCK");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        UUID product = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id",
                UUID.class, organization, UniqueCode.of("M"), uom);
        // Standing orders are entered in crates (12 L) with a different quantity each: the conversion must be looked up once
        // for the pair, not once per distinct quantity.
        UUID crate = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Crate') RETURNING id", UUID.class, UniqueCode.of("CR"));
        jdbc.update("INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor) VALUES (?, ?, ?, 12)", product, crate, uom);
        for (int i = 0; i < standingOrders; i++) {
            UUID customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'C') RETURNING id",
                    UUID.class, organization, UniqueCode.of("C"));
            UUID template = jdbc.queryForObject("""
                    INSERT INTO sales.recurring_order_template (organization_id, location_id, customer_id, starts_on)
                    VALUES (?, ?, ?, DATE '2029-12-01') RETURNING id
                    """, UUID.class, organization, shop, customer);
            jdbc.update("""
                    INSERT INTO sales.recurring_order_template_slot (template_id, position, kind, product_id, uom_id, quantity)
                    VALUES (?, 0, 'DAILY', ?, ?, ?)
                    """, template, product, crate, i + 1);
        }
        for (int i = 0; i < orders; i++) {
            UUID customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'C') RETURNING id",
                    UUID.class, organization, UniqueCode.of("C"));
            UUID order = jdbc.queryForObject("""
                    INSERT INTO sales.sales_order (organization_id, location_id, customer_id, order_no, status, occurred_at)
                    VALUES (?, ?, ?, ?, 'DRAFT', TIMESTAMPTZ '2030-01-07 05:00:00+00') RETURNING id
                    """, UUID.class, organization, shop, customer, UniqueCode.of("SO"));
            jdbc.update("""
                    INSERT INTO sales.sales_order_line (sales_order_id, line_no, product_id, uom_id, ordered_quantity, entered_quantity)
                    VALUES (?, 1, ?, ?, 2, 2)
                    """, order, product, uom);
        }
        return organization;
    }

    private void signInAsSuperAdmin() {
        UUID account = TestIdentities.superAdmin(jdbc);
        CurrentUser user = resolvers.stream().filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow().resolve(account).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @Test
    @DisplayName("the statements are the same for 3 standing orders (3 distinct crate quantities) and 2 orders as for 25 (25 distinct quantities) and 20")
    void costIsFlat() {
        UUID small = company(3, 2);
        UUID big = company(25, 20);
        signInAsSuperAdmin();

        var few = StatementCount.of(entityManagerFactory, () -> demand.demand(small, DAY, null, null));
        var many = StatementCount.of(entityManagerFactory, () -> demand.demand(big, DAY, null, null));

        assertThat(few.result().rows()).hasSize(1);
        assertThat(many.result().rows()).hasSize(1);
        assertThat(few.result().rows().getFirst().subscription()).as("crates 1+2+3 at 12 L").isEqualByComparingTo("72");
        assertThat(many.result().rows().getFirst().subscription()).as("crates 1..25 at 12 L").isEqualByComparingTo("3900");
        assertThat(many.result().rows().getFirst().drafted()).isEqualByComparingTo("40");
        assertThat(many.statements()).isEqualTo(few.statements());
    }
}
