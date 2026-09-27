package com.oakebase.supplier;

import com.oakebase.supplier.api.query.SupplierQuery;
import com.oakebase.supplier.api.view.SupplierSummary;
import com.oakebase.supplier.api.view.SupplierView;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The contract other modules depend on, exercised the way they will use it: through
 * {@code SupplierQuery}, never through {@code SupplierService}. See {@code CatalogPublishedApiIT}
 * for why this exists as its own class and why the fixtures are raw SQL.
 */
@DisplayName("supplier published API")
class SupplierPublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Autowired
    private SupplierQuery suppliers;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID activeSupplier;
    private UUID archivedSupplier;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void seed() {
        organization = TestIdentities.MAIN_ORGANIZATION;

        activeSupplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier
                    (organization_id, code, name, supplier_kind, preferred_payment_method,
                     mobile_banking_provider, mobile_banking_number)
                VALUES (?, ?, 'Agro Traders', 'INDIVIDUAL', 'MOBILE_BANKING', 'BKASH', '01712345678')
                RETURNING id
                """, UUID.class, organization, unique("SUP"));

        archivedSupplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name, status)
                VALUES (?, ?, 'Old Vendor', 'ARCHIVED') RETURNING id
                """, UUID.class, organization, unique("OLD"));
    }

    @Test
    @DisplayName("existsAndActive is true only for a live supplier")
    void existsAndActive() {
        assertThat(suppliers.existsAndActive(activeSupplier)).isTrue();
        assertThat(suppliers.existsAndActive(archivedSupplier)).isFalse();
        assertThat(suppliers.existsAndActive(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("organizationOf resolves a supplier to its scope")
    void organizationOf() {
        assertThat(suppliers.organizationOf(activeSupplier)).contains(organization);
        assertThat(suppliers.organizationOf(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("findById returns a view carrying the settlement details purchasing will read")
    void findByIdCarriesSettlementDetails() {
        SupplierView view = suppliers.findById(activeSupplier).orElseThrow();
        assertThat(view.name()).isEqualTo("Agro Traders");
        assertThat(view.preferredPaymentMethod().name()).isEqualTo("MOBILE_BANKING");
        assertThat(view.mobileBankingProvider().name()).isEqualTo("BKASH");
        assertThat(view.mobileBankingNumber()).isEqualTo("01712345678");
    }

    @Test
    @DisplayName("findById is empty for an unknown id")
    void findByIdEmpty() {
        assertThat(suppliers.findById(UUID.randomUUID())).isEmpty();
    }

    // ---------------------------------------------------------------- database constraints

    @Test
    @DisplayName("the supplier_kind CHECK constraint fires on raw SQL, bypassing the service entirely")
    void supplierKindCheckConstraintFiresOnRawSql() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO supplier.supplier (organization_id, code, name, supplier_kind)
                VALUES (?, ?, 'Raw check test', 'PERSON')
                """, organization, unique("RAW")))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("supplier_kind_valid");
    }

    @Test
    @DisplayName("the preferred_payment_method CHECK constraint fires on raw SQL")
    void paymentMethodCheckConstraintFiresOnRawSql() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO supplier.supplier
                    (organization_id, code, name, preferred_payment_method)
                VALUES (?, ?, 'Raw check test', 'CRYPTO')
                """, organization, unique("RAW")))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("supplier_payment_method_valid");
    }

    @Test
    @DisplayName("the payment_terms_days CHECK constraint fires on raw SQL")
    void paymentTermsCheckConstraintFiresOnRawSql() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO supplier.supplier (organization_id, code, name, payment_terms_days)
                VALUES (?, ?, 'Raw check test', -1)
                """, organization, unique("RAW")))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("supplier_payment_terms_not_negative");
    }

    @Test
    @DisplayName("summariesOf names every id that exists in one statement, drops unknown ids, and runs nothing for none")
    void summariesOf() {
        String firstCode = "S" + (System.nanoTime() % 100000000L);
        UUID first = jdbc.queryForObject("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, organization, firstCode, "Supplier one");
        String secondCode = "S" + (System.nanoTime() % 100000000L);
        UUID second = jdbc.queryForObject("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, organization, secondCode, "Supplier two");
        String thirdCode = "T" + (System.nanoTime() % 100000000L);
        UUID third = jdbc.queryForObject("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, organization, thirdCode, "Supplier three");
        UUID unknown = UUID.randomUUID();

        StatementCount.Counted<Map<UUID, SupplierSummary>> counted = StatementCount.of(entityManagerFactory,
                () -> suppliers.summariesOf(List.of(first, second, third, unknown)));

        assertThat(counted.result()).containsOnlyKeys(first, second, third);
        assertThat(counted.result().get(first).code().value()).isEqualTo(firstCode);
        assertThat(counted.result().get(first).name()).isEqualTo("Supplier one");
        assertThat(counted.statements()).as("one IN query for four ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> suppliers.summariesOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }
}
