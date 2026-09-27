package com.oakebase.customer;

import com.oakebase.customer.api.command.CustomerRegistration;
import com.oakebase.customer.api.query.CreditPolicyQuery;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.type.PriceCategory;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.customer.api.view.CustomerView;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The contract other modules depend on, exercised the way they will use it: through
 * {@code CustomerQuery}/{@code CreditPolicyQuery}, never through {@code CustomerService}. See
 * {@code SupplierPublishedApiIT} for why this exists as its own class and why the fixtures are raw
 * SQL.
 */
@DisplayName("customer published API")
class CustomerPublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Autowired
    private CustomerQuery customers;

    @Autowired
    private CreditPolicyQuery creditPolicy;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CustomerRegistration registration;

    @Autowired
    private List<PrincipalResolver> resolvers;

    private UUID organization;
    private UUID activeCustomer;
    private UUID archivedCustomer;
    private UUID customerWithNoLimit;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void seed() {
        organization = TestIdentities.MAIN_ORGANIZATION;

        activeCustomer = jdbc.queryForObject("""
                INSERT INTO customer.customer
                    (organization_id, code, name, stage, credit_limit)
                VALUES (?, ?, 'Rahim General Store', 'CUSTOMER', 50000.0000) RETURNING id
                """, UUID.class, organization, unique("CUST"));

        archivedCustomer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name, status)
                VALUES (?, ?, 'Old Customer', 'ARCHIVED') RETURNING id
                """, UUID.class, organization, unique("OLD"));

        customerWithNoLimit = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name)
                VALUES (?, ?, 'No Limit Set Yet') RETURNING id
                """, UUID.class, organization, unique("NOLIM"));
    }

    @Test
    @DisplayName("existsAndActive is true only for a live customer")
    void existsAndActive() {
        assertThat(customers.existsAndActive(activeCustomer)).isTrue();
        assertThat(customers.existsAndActive(archivedCustomer)).isFalse();
        assertThat(customers.existsAndActive(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("organizationOf resolves a customer to its scope")
    void organizationOf() {
        assertThat(customers.organizationOf(activeCustomer)).contains(organization);
        assertThat(customers.organizationOf(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("findById returns a view carrying the pipeline stage")
    void findByIdCarriesStage() {
        CustomerView view = customers.findById(activeCustomer).orElseThrow();
        assertThat(view.name()).isEqualTo("Rahim General Store");
        assertThat(view.stage().name()).isEqualTo("CUSTOMER");
    }

    @Test
    @DisplayName("findById is empty for an unknown id")
    void findByIdEmpty() {
        assertThat(customers.findById(UUID.randomUUID())).isEmpty();
    }

    // ---------------------------------------------------------------- CreditPolicyQuery

    @Test
    @DisplayName("creditLimitOf returns the stored limit for an active customer")
    void creditLimitOfReturnsStoredLimit() {
        assertThat(creditPolicy.creditLimitOf(activeCustomer)).isPresent();
        assertThat(creditPolicy.creditLimitOf(activeCustomer).orElseThrow())
                .isEqualByComparingTo("50000.0000");
    }

    @Test
    @DisplayName("creditLimitOf is empty when no limit has been set — NULL, not zero")
    void creditLimitOfEmptyWhenNotSet() {
        assertThat(creditPolicy.creditLimitOf(customerWithNoLimit)).isEmpty();
    }

    @Test
    @DisplayName("creditLimitOf is empty for an archived customer — the safe, closed answer")
    void creditLimitOfEmptyForArchived() {
        assertThat(creditPolicy.creditLimitOf(archivedCustomer)).isEmpty();
    }

    @Test
    @DisplayName("creditLimitOf is empty for an unknown id")
    void creditLimitOfEmptyForUnknown() {
        assertThat(creditPolicy.creditLimitOf(UUID.randomUUID())).isEmpty();
    }

    // ---------------------------------------------------------------- database constraints

    @Test
    @DisplayName("the stage CHECK constraint fires on raw SQL, bypassing the service entirely")
    void stageCheckConstraintFiresOnRawSql() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO customer.customer (organization_id, code, name, stage)
                VALUES (?, ?, 'Raw check test', 'WON')
                """, organization, unique("RAW")))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("customer_stage_valid");
    }

    @Test
    @DisplayName("the credit_limit CHECK constraint fires on raw SQL")
    void creditLimitCheckConstraintFiresOnRawSql() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO customer.customer (organization_id, code, name, credit_limit)
                VALUES (?, ?, 'Raw check test', -1)
                """, organization, unique("RAW")))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("customer_credit_limit_not_negative");
    }

    // ---------------------------------------------------------------- plan 16: phone lookup, counter registration

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(UUID accountId) {
        CurrentUser user = resolvers.stream()
                .filter(resolver -> resolver.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(accountId).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @Test
    @DisplayName("findByPhone matches however the number is spaced, only within the organization")
    void findByPhone() {
        jdbc.update("UPDATE customer.customer SET phone = '01711000000' WHERE id = ?", activeCustomer);
        UUID otherOrganization = TestIdentities.organization(jdbc, "PHO");

        assertThat(customers.findByPhone(organization, "01711-000 000")).map(CustomerView::id)
                .contains(activeCustomer);
        assertThat(customers.findByPhone(organization, "01999999999")).isEmpty();
        assertThat(customers.findByPhone(otherOrganization, "01711000000")).isEmpty();
        assertThatThrownBy(() -> customers.findByPhone(organization, "call me"))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("CUSTOMER.PHONE_INVALID");
    }

    @Test
    @DisplayName("registerAtCounter creates an active CUSTOMER from the walk-in with a generated code, "
            + "skipping a code someone typed by hand, and refuses a phone number already taken")
    void registerAtCounter() {
        UUID admin = TestIdentities.account(jdbc, "counter", organization);
        TestIdentities.assign(jdbc, admin, TestIdentities.role(jdbc, "CNT", "Counter", organization,
                "CUSTOMER.MANAGE", "CUSTOMER.READ"), "ORGANIZATION", organization);
        authenticateAs(admin);
        jdbc.update("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, 'C-000001', 'Typed by hand')
                """, organization);

        CustomerView created = registration.registerAtCounter(organization, "Rahim", "01711 222 333",
                PriceCategory.RETAIL);

        assertThat(created.code().value()).isEqualTo("C-000002");
        assertThat(created.phone()).isEqualTo("01711222333");
        assertThat(created.priceCategory()).isEqualTo(PriceCategory.RETAIL);
        assertThat(created.stage()).isEqualTo(CustomerStage.CUSTOMER);
        assertThat(created.source()).isEqualTo(CustomerSource.WALK_IN);

        assertThatThrownBy(() -> registration.registerAtCounter(organization, "Karim", "01711222333", null))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("CUSTOMER.PHONE_TAKEN");
    }

    @Test
    @DisplayName("registerAtCounter needs CUSTOMER.MANAGE — a sell-only counter account cannot create customers")
    void registerAtCounterNeedsManage() {
        UUID seller = TestIdentities.account(jdbc, "seller", organization);
        TestIdentities.assign(jdbc, seller, TestIdentities.role(jdbc, "SLO", "Seller", organization,
                "CUSTOMER.READ"), "ORGANIZATION", organization);
        authenticateAs(seller);

        assertThatThrownBy(() -> registration.registerAtCounter(organization, "Rahim", "01711444555", null))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("COMMON.FORBIDDEN");
        assertThat(customers.findByPhone(organization, "01711444555")).isEmpty();
    }

    @Test
    @DisplayName("summariesOf names every id that exists in one statement, drops unknown ids, and runs nothing for none")
    void summariesOf() {
        String firstCode = "S" + (System.nanoTime() % 100000000L);
        UUID first = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, organization, firstCode, "Customer one");
        String secondCode = "S" + (System.nanoTime() % 100000000L);
        UUID second = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, organization, secondCode, "Customer two");
        String thirdCode = "T" + (System.nanoTime() % 100000000L);
        UUID third = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, organization, thirdCode, "Customer three");
        UUID unknown = UUID.randomUUID();

        StatementCount.Counted<Map<UUID, CustomerSummary>> counted = StatementCount.of(entityManagerFactory,
                () -> customers.summariesOf(List.of(first, second, third, unknown)));

        assertThat(counted.result()).containsOnlyKeys(first, second, third);
        assertThat(counted.result().get(first).code().value()).isEqualTo(firstCode);
        assertThat(counted.result().get(first).name()).isEqualTo("Customer one");
        assertThat(counted.statements()).as("one IN query for four ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> customers.summariesOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }
}
