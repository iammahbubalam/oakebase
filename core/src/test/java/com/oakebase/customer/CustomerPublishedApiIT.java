package com.oakebase.customer;

import com.oakebase.customer.api.query.CreditPolicyQuery;
import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.view.CustomerView;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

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
    private CustomerQuery customers;

    @Autowired
    private CreditPolicyQuery creditPolicy;

    @Autowired
    private JdbcTemplate jdbc;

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
}
