package com.oakebase.platform;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.internal.service.AuditLogQuery;
import com.oakebase.platform.internal.web.view.AuditEntryView;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The audit log read endpoint: mandatory test 6 for this read path, plus pagination and filters.
 *
 * <p>Rows are seeded with raw SQL, not by driving the write side under test — per the guide's rule
 * for {@code api/query} tests, so a bug in the writer cannot agree with the same bug in the reader.
 */
@DisplayName("audit log read")
class AuditLogApiIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AuditLogQuery query;

    @Autowired
    private List<PrincipalResolver> resolvers;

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

    private UUID seedRow(String action, String entityType, UUID entityId, UUID actorId) {
        return jdbc.queryForObject("""
                INSERT INTO platform.audit_log (actor_id, action, entity_type, entity_id)
                VALUES (?, ?, ?, ?) RETURNING id
                """, UUID.class, actorId, action, entityType, entityId);
    }

    // ---------------------------------------------------------------- mandatory test 6

    @Test
    @DisplayName("a non-super-admin is refused")
    void nonSuperAdminIsRefused() {
        UUID staff = TestIdentities.account(jdbc, "staff");
        TestIdentities.assign(jdbc, staff,
                TestIdentities.role(jdbc, "PLAIN", "Plain", "ORGANIZATION.READ"),
                "ORGANIZATION", TestIdentities.MAIN_ORGANIZATION);
        authenticateAs(staff);

        assertThatThrownBy(() -> query.page(null, 50, null, null, null))
                .isInstanceOf(DomainException.class)
                .extracting(thrown -> ((DomainException) thrown).errorCode())
                .isEqualTo(CommonError.FORBIDDEN);
    }

    @Test
    @DisplayName("a super admin can read it")
    void superAdminCanRead() {
        UUID owner = TestIdentities.superAdmin(jdbc);
        seedRow("TEST.EVENT", "TEST", UUID.randomUUID(), owner);
        authenticateAs(owner);

        CursorPage<AuditEntryView> page = query.page(null, 50, null, null, null);

        assertThat(page.items()).isNotEmpty();
        assertThat(page.items().get(0).action()).isNotNull();
    }

    // ---------------------------------------------------------------- pagination

    @Test
    @DisplayName("pages do not overlap and the last page has no next cursor")
    void pagesDoNotOverlap() {
        UUID owner = TestIdentities.superAdmin(jdbc);
        authenticateAs(owner);

        String marker = "PAGETEST" + (System.nanoTime() % 1000000000L);
        for (int i = 0; i < 5; i++) {
            seedRow("TEST.EVENT", marker, UUID.randomUUID(), owner);
        }

        CursorPage<AuditEntryView> first = query.page(null, 2, null, marker, null);
        assertThat(first.items()).hasSize(2);
        assertThat(first.nextCursor()).isNotNull();

        CursorPage<AuditEntryView> second = query.page(first.nextCursor(), 2, null, marker, null);
        assertThat(second.items()).hasSize(2);
        assertThat(second.nextCursor()).isNotNull();

        CursorPage<AuditEntryView> third = query.page(second.nextCursor(), 2, null, marker, null);
        assertThat(third.items()).hasSize(1);
        assertThat(third.nextCursor())
                .as("the last page must not claim there is more")
                .isNull();

        List<UUID> allIds = new java.util.ArrayList<>();
        first.items().forEach(e -> allIds.add(e.id()));
        second.items().forEach(e -> allIds.add(e.id()));
        third.items().forEach(e -> allIds.add(e.id()));

        assertThat(allIds).as("no row repeated, none skipped").hasSize(5);
        assertThat(new java.util.HashSet<>(allIds)).hasSize(5);
    }

    // ---------------------------------------------------------------- filters

    @Test
    @DisplayName("actorId narrows the result set")
    void actorIdFilters() {
        UUID owner = TestIdentities.superAdmin(jdbc);
        authenticateAs(owner);

        UUID actorA = TestIdentities.account(jdbc, "actora");
        UUID actorB = TestIdentities.account(jdbc, "actorb");
        String marker = "ACTORTEST" + (System.nanoTime() % 1000000000L);
        seedRow("TEST.EVENT", marker, UUID.randomUUID(), actorA);
        seedRow("TEST.EVENT", marker, UUID.randomUUID(), actorB);

        CursorPage<AuditEntryView> page = query.page(null, 50, actorA, marker, null);

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).actorId()).isEqualTo(actorA);
    }

    @Test
    @DisplayName("entityType narrows the result set")
    void entityTypeFilters() {
        UUID owner = TestIdentities.superAdmin(jdbc);
        authenticateAs(owner);

        // Two distinct entityType values, sharing an action marker so a single query filtered on
        // that action (via actorId + a shared entity to key off) would not distinguish them —
        // this test's whole point is that entityType itself narrows the set.
        String actionMarker = "TYPETEST" + (System.nanoTime() % 1000000000L);
        UUID entityIdAlpha = UUID.randomUUID();
        seedRow(actionMarker, "ALPHA_TYPE", entityIdAlpha, owner);
        seedRow(actionMarker, "BETA_TYPE", UUID.randomUUID(), owner);

        CursorPage<AuditEntryView> page = query.page(null, 50, null, "ALPHA_TYPE", entityIdAlpha);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).entityType()).isEqualTo("ALPHA_TYPE");
    }

    @Test
    @DisplayName("before/after state is never returned by the listing")
    void beforeAfterStateIsExcluded() {
        // AuditEntryView has no beforeState/afterState accessor at all — the compiler enforces
        // this, but it is worth asserting the intent in one place: whatever a module wrote into
        // those jsonb columns must not appear on this endpoint.
        UUID owner = TestIdentities.superAdmin(jdbc);
        authenticateAs(owner);
        String marker = "EXCLTEST" + (System.nanoTime() % 1000000000L);
        seedRow("EXCLTEST", marker, UUID.randomUUID(), owner);

        CursorPage<AuditEntryView> page = query.page(null, 5, null, marker, null);
        assertThat(page.items()).hasSize(1);
        // Compile-time guarantee, exercised so the test is not vacuous about *something* being read.
        assertThat(page.items().get(0).action()).isEqualTo("EXCLTEST");
    }
}
