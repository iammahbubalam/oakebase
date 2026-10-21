package com.oakebase.accounting;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code accounting.posting_rule} as the database enforces it (core plan 43, X1), by raw SQL that bypasses the service:
 * the role list agrees with {@code AccountRole}, a rule needs a condition, and two active rules cannot set the same ones.
 */
@DisplayName("posting rule table")
class PostingRuleSchemaIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID account;

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("INSERT INTO organization.organization (code, name) VALUES (?, 'Rules Co') RETURNING id",
                UUID.class, UniqueCode.of("PR"));
        account = account("4100");
    }

    private UUID account(String code) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance)
                VALUES (?, ?, 'Account', 'INCOME', 'CREDIT') RETURNING id
                """, UUID.class, organization, code);
    }

    private void insert(String role, UUID location, UUID orgUnit, UUID category, String payment, String reason, String status) {
        jdbc.update("""
                INSERT INTO accounting.posting_rule (organization_id, role, location_id, org_unit_id, product_category_id,
                                                     payment_method, reason_code, account_id, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, organization, role, location, orgUnit, category, payment, reason, account, status);
    }

    private void insertActive(String role, UUID location, String payment) {
        insert(role, location, null, null, payment, null, "ACTIVE");
    }

    @Test
    @DisplayName("the role CHECK accepts exactly the roles that are not control roles - in lockstep with AccountRole")
    void roleListMatchesTheEnum() {
        for (AccountRole role : AccountRole.values()) {
            // a distinct payment method per role keeps the unique index out of this test
            Runnable insert = () -> insertActive(role.name(), null, "P_" + role.name());

            if (role.isControl()) {
                assertThatThrownBy(insert::run).as(role.name()).hasMessageContaining("posting_rule_role_valid");
            } else {
                insert.run();
            }
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.posting_rule WHERE organization_id = ?",
                Integer.class, organization)).isEqualTo((int) java.util.Arrays.stream(AccountRole.values())
                .filter(role -> !role.isControl()).count());
    }

    @Test
    @DisplayName("a rule must name at least one condition, and a code may not be blank")
    void conditionsAreRequired() {
        assertThatThrownBy(() -> insert("CASH", null, null, null, null, null, "ACTIVE"))
                .hasMessageContaining("posting_rule_has_condition");
        assertThatThrownBy(() -> insert("CASH", null, null, null, "", null, "ACTIVE"))
                .hasMessageContaining("posting_rule_codes_normalised");
        assertThatThrownBy(() -> insert("CASH", null, null, null, null, "", "ACTIVE"))
                .hasMessageContaining("posting_rule_codes_normalised");
        assertThatThrownBy(() -> insert("CASH", UUID.randomUUID(), null, null, null, null, "SOMETIMES"))
                .hasMessageContaining("posting_rule_status_valid");
    }

    @Test
    @DisplayName("codes are stored trimmed and upper case: 'cash' and ' CASH' are refused, so 'cash' and 'CASH' can never both be active")
    void codesAreNormalised() {
        assertThatThrownBy(() -> insert("CASH", null, null, null, "cash", null, "ACTIVE"))
                .hasMessageContaining("posting_rule_codes_normalised");
        assertThatThrownBy(() -> insert("CASH", null, null, null, " CASH", null, "ACTIVE"))
                .hasMessageContaining("posting_rule_codes_normalised");
        assertThatThrownBy(() -> insert("CASH", null, null, null, null, "recount", "ACTIVE"))
                .hasMessageContaining("posting_rule_codes_normalised");
        insert("CASH", null, null, null, "CASH", null, "ACTIVE");
        insert("CASH", null, null, null, "MOBILE_BANKING", "RECOUNT", "ACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.posting_rule WHERE organization_id = ?",
                Integer.class, organization)).isEqualTo(2);
    }

    @Test
    @DisplayName("two active rules for a role cannot set exactly the same conditions - unset fields count as equal")
    void duplicateActiveRulesAreRefused() {
        UUID shop = UUID.randomUUID();
        insertActive("CASH", shop, null);

        assertThatThrownBy(() -> insertActive("CASH", shop, null)).hasMessageContaining("posting_rule_active_unique");
        insertActive("CASH", shop, "CASH");
        insertActive("CASH", UUID.randomUUID(), null);
        insertActive("BANK", shop, null);
        assertThatThrownBy(() -> insertActive("CASH", shop, "CASH")).hasMessageContaining("posting_rule_active_unique");
    }

    @Test
    @DisplayName("archived rules are not unique: the same conditions may be archived any number of times, and one active alongside")
    void archivedRulesMayRepeat() {
        UUID shop = UUID.randomUUID();
        insert("CASH", shop, null, null, null, null, "ARCHIVED");
        insert("CASH", shop, null, null, null, null, "ARCHIVED");
        insertActive("CASH", shop, null);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.posting_rule WHERE location_id = ?", Integer.class, shop))
                .isEqualTo(3);
    }

    @Test
    @DisplayName("rules for different organizations do not collide on the same conditions")
    void organizationsDoNotCollide() {
        UUID shop = UUID.randomUUID();
        insertActive("CASH", shop, null);
        UUID other = jdbc.queryForObject("INSERT INTO organization.organization (code, name) VALUES (?, 'Other') RETURNING id",
                UUID.class, UniqueCode.of("PO"));
        UUID otherAccount = jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance)
                VALUES (?, '4100', 'Account', 'INCOME', 'CREDIT') RETURNING id
                """, UUID.class, other);

        jdbc.update("""
                INSERT INTO accounting.posting_rule (organization_id, role, location_id, account_id) VALUES (?, 'CASH', ?, ?)
                """, other, shop, otherAccount);
    }

    @Test
    @DisplayName("a rule must point at an account that exists")
    void accountMustExist() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO accounting.posting_rule (organization_id, role, location_id, account_id) VALUES (?, 'CASH', ?, ?)
                """, organization, UUID.randomUUID(), UUID.randomUUID())).hasMessageContaining("account_id");
    }
}
