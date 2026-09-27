package com.oakebase.organization;

import com.oakebase.organization.api.query.BranchQuery;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.query.WarehouseQuery;
import com.oakebase.organization.api.type.WarehouseType;
import com.oakebase.organization.api.view.BranchSummary;
import com.oakebase.organization.api.view.BranchView;
import com.oakebase.organization.api.view.WarehouseSummary;
import com.oakebase.organization.api.view.WarehouseView;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The contract other modules depend on, exercised the way they will use it: through the interfaces
 * in {@code organization.api.query}, never through the services.
 *
 * <p>Written because these methods had no coverage at all. {@code OrganizationApiIT} drives the
 * HTTP surface, which happens to leave the published surface — the part {@code inventory},
 * {@code sales} and {@code accounting} will actually call — completely untested. A change to any
 * of them would have broken those modules with a green build.
 *
 * <p>Data is inserted with raw SQL rather than through the services, so a bug in a service cannot
 * make a query test pass by agreeing with it.
 */
@DisplayName("organization published API")
class PublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Autowired
    private OrganizationQuery organizations;

    @Autowired
    private BranchQuery branches;

    @Autowired
    private WarehouseQuery warehouses;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID activeOrg;
    private UUID archivedOrg;
    private UUID activeBranch;
    private UUID archivedBranch;
    private UUID strictWarehouse;
    private UUID permissiveWarehouse;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void seed() {
        activeOrg = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name, timezone)
                VALUES (?, 'Active Co', 'Asia/Dhaka') RETURNING id
                """, UUID.class, unique("AO"));

        archivedOrg = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name, status)
                VALUES (?, 'Archived Co', 'ARCHIVED') RETURNING id
                """, UUID.class, unique("XO"));

        activeBranch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name)
                VALUES (?, ?, 'Active Branch') RETURNING id
                """, UUID.class, activeOrg, unique("AB"));

        archivedBranch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name, status)
                VALUES (?, ?, 'Archived Branch', 'ARCHIVED') RETURNING id
                """, UUID.class, activeOrg, unique("XB"));

        // Warehouses hang off the organization, never a branch.
        strictWarehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse
                    (organization_id, code, name, type, allow_negative_stock)
                VALUES (?, ?, 'Strict Store', 'MAIN', false) RETURNING id
                """, UUID.class, activeOrg, unique("SW"));

        permissiveWarehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse
                    (organization_id, code, name, type, allow_negative_stock)
                VALUES (?, ?, 'Shop Floor', 'RETAIL', true) RETURNING id
                """, UUID.class, activeOrg, unique("PW"));
    }

    // ---------------------------------------------------------------- existence

    @Test
    @DisplayName("activeOrganizationIds lists the live organizations and leaves out the archived")
    void activeOrganizationIds() {
        assertThat(organizations.activeOrganizationIds()).contains(activeOrg).doesNotContain(archivedOrg);
    }

    @Test
    @DisplayName("existsAndActive is true only for a live record")
    void existsAndActive() {
        assertThat(organizations.existsAndActive(activeOrg)).isTrue();
        assertThat(organizations.existsAndActive(archivedOrg)).isFalse();
        assertThat(organizations.existsAndActive(UUID.randomUUID())).isFalse();

        assertThat(branches.existsAndActive(activeBranch)).isTrue();
        assertThat(branches.existsAndActive(archivedBranch)).isFalse();
        assertThat(branches.existsAndActive(UUID.randomUUID())).isFalse();

        assertThat(warehouses.existsAndActive(strictWarehouse)).isTrue();
        assertThat(warehouses.existsAndActive(UUID.randomUUID())).isFalse();
    }

    // ---------------------------------------------------------------- inventory's hot path

    @Test
    @DisplayName("allowsNegativeStock reflects the stored flag")
    void allowsNegativeStock() {
        assertThat(warehouses.allowsNegativeStock(strictWarehouse)).isFalse();
        assertThat(warehouses.allowsNegativeStock(permissiveWarehouse)).isTrue();
    }

    @Test
    @DisplayName("an unknown warehouse denies negative stock rather than throwing")
    void unknownWarehouseDenies() {
        // Inventory asks this before every issue. A missing warehouse must surface as a refused
        // movement, not as an exception in the middle of a posting — and it must fail closed.
        assertThat(warehouses.allowsNegativeStock(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("organizationOf resolves a warehouse to its scope")
    void organizationOf() {
        // Inventory uses this to place a stock movement in a scope. There is no branchOf —
        // a warehouse has no branch.
        assertThat(warehouses.organizationOf(strictWarehouse)).contains(activeOrg);
        assertThat(warehouses.organizationOf(UUID.randomUUID())).isEmpty();
    }

    // ---------------------------------------------------------------- accounting's calendar

    @Test
    @DisplayName("timezoneOf returns the business zone, not UTC")
    void timezoneOf() {
        // Accounting uses this to decide which fiscal period a timestamp falls in. Returning UTC
        // here would put every late-evening transaction in Dhaka into the following day.
        assertThat(organizations.timezoneOf(activeOrg)).isEqualTo(ZoneId.of("Asia/Dhaka"));
    }

    // ---------------------------------------------------------------- listings

    @Test
    @DisplayName("branches list by organization, archived included, ordered by code")
    void branchesByOrganization() {
        List<BranchView> found = branches.findByOrganization(activeOrg);

        assertThat(found).hasSize(2);
        assertThat(found).extracting(b -> b.id())
                .containsExactlyInAnyOrder(activeBranch, archivedBranch);
        assertThat(found).extracting(b -> b.code().value()).isSorted();
    }

    @Test
    @DisplayName("warehouses list by organization, with type and flag intact")
    void warehousesByOrganization() {
        List<WarehouseView> found = warehouses.findByOrganization(activeOrg);

        assertThat(found).hasSize(2);
        assertThat(found).extracting(warehouse -> warehouse.type())
                .containsExactlyInAnyOrder(WarehouseType.MAIN, WarehouseType.RETAIL);
        assertThat(found).filteredOn(warehouse -> warehouse.allowNegativeStock()).hasSize(1);
    }

    @Test
    @DisplayName("findById returns a view, never an entity")
    void findByIdReturnsViews() {
        assertThat(organizations.findById(activeOrg)).isPresent();
        assertThat(organizations.findById(UUID.randomUUID())).isEmpty();

        BranchView branch = branches.findById(activeBranch).orElseThrow();
        assertThat(branch.organizationId()).isEqualTo(activeOrg);
        assertThat(branch.name()).isEqualTo("Active Branch");
    }

    @Test
    @DisplayName("summariesOf names every id that exists in one statement, drops unknown ids, and runs nothing for none")
    void summariesOfWarehouses() {
        String firstCode = "S" + (System.nanoTime() % 100000000L);
        UUID first = jdbc.queryForObject("INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, activeOrg, firstCode, "Warehouse one");
        String secondCode = "S" + (System.nanoTime() % 100000000L);
        UUID second = jdbc.queryForObject("INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, activeOrg, secondCode, "Warehouse two");
        String thirdCode = "T" + (System.nanoTime() % 100000000L);
        UUID third = jdbc.queryForObject("INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, activeOrg, thirdCode, "Warehouse three");
        UUID unknown = UUID.randomUUID();

        StatementCount.Counted<Map<UUID, WarehouseSummary>> counted = StatementCount.of(entityManagerFactory,
                () -> warehouses.summariesOf(List.of(first, second, third, unknown)));

        assertThat(counted.result()).containsOnlyKeys(first, second, third);
        assertThat(counted.result().get(first).code().value()).isEqualTo(firstCode);
        assertThat(counted.result().get(first).name()).isEqualTo("Warehouse one");
        assertThat(counted.statements()).as("one IN query for four ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> warehouses.summariesOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }

    @Test
    @DisplayName("summariesOf names every id that exists in one statement, drops unknown ids, and runs nothing for none")
    void summariesOfBranches() {
        String firstCode = "S" + (System.nanoTime() % 100000000L);
        UUID first = jdbc.queryForObject("INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, activeOrg, firstCode, "Branch one");
        String secondCode = "S" + (System.nanoTime() % 100000000L);
        UUID second = jdbc.queryForObject("INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, activeOrg, secondCode, "Branch two");
        String thirdCode = "T" + (System.nanoTime() % 100000000L);
        UUID third = jdbc.queryForObject("INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, activeOrg, thirdCode, "Branch three");
        UUID unknown = UUID.randomUUID();

        StatementCount.Counted<Map<UUID, BranchSummary>> counted = StatementCount.of(entityManagerFactory,
                () -> branches.summariesOf(List.of(first, second, third, unknown)));

        assertThat(counted.result()).containsOnlyKeys(first, second, third);
        assertThat(counted.result().get(first).code().value()).isEqualTo(firstCode);
        assertThat(counted.result().get(first).name()).isEqualTo("Branch one");
        assertThat(counted.statements()).as("one IN query for four ids").isEqualTo(1);
        assertThat(StatementCount.of(entityManagerFactory, () -> branches.summariesOf(List.of())).statements())
                .as("no ids, no query").isZero();
    }
}
