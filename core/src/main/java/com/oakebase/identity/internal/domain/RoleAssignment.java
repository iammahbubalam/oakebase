package com.oakebase.identity.internal.domain;

import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One user holds one role, within one scope. <em>Rahim is Warehouse Manager at Warehouse A.</em>
 *
 * <p>Its own aggregate, not a collection on {@link Account}: granting a role would otherwise be a
 * write to the account, and every login would load every assignment a user has ever held. A user
 * may hold several, and effective permissions are their union — no precedence, no negative grants.
 *
 * <p><strong>Immutable once created.</strong> Changing who holds what is a revoke and a grant, both
 * auditable, rather than an update that leaves no trace of what it replaced.
 *
 * <p>That is why this does <em>not</em> extend {@code AuditableEntity}. A row that is never updated
 * has no {@code updated_at}, no {@code updated_by}, and nothing for {@code @Version} to protect —
 * carrying them would advertise an update path that must not exist. It keeps {@code granted_at} and
 * {@code granted_by} instead, which say the same thing about a grant and are honest about the rest.
 *
 * <p>The id and equality are declared here rather than pulled into a shared {@code ImmutableEntity}
 * superclass: this is the first append-only row in the system, and spec §7.5 lists four more
 * arriving with {@code inventory} and {@code accounting}. Extract it when the second one exists.
 */
@Entity
@Table(name = "role_assignment", schema = "identity")
public class RoleAssignment {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "role_id", nullable = false, updatable = false)
    private UUID roleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type", nullable = false, length = 20, updatable = false)
    private ScopeType scopeType;

    /**
     * Points into another module's schema, so no foreign key — spec §7.1. Validity is checked by
     * the service through {@code ScopeHierarchy} before the row is written.
     */
    @Column(name = "scope_id", nullable = false, updatable = false)
    private UUID scopeId;

    @Column(name = "granted_by", updatable = false)
    private UUID grantedBy;

    @Column(name = "granted_at", nullable = false, updatable = false)
    private Instant grantedAt;

    protected RoleAssignment() {
    }

    private RoleAssignment(UUID accountId, UUID roleId, ScopeRef scope, UUID grantedBy) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.roleId = Objects.requireNonNull(roleId, "roleId");
        Objects.requireNonNull(scope, "scope");
        this.scopeType = scope.type();
        this.scopeId = scope.id();
        this.grantedBy = grantedBy;
        this.grantedAt = Instant.now();
    }

    /**
     * @param grantedBy who granted it. Nullable only for the seed, which runs before any user
     *                  exists — every other path records an actor.
     */
    public static RoleAssignment grant(UUID accountId, UUID roleId, ScopeRef scope, UUID grantedBy) {
        return new RoleAssignment(accountId, roleId, scope, grantedBy);
    }

    /** Rebuilt rather than stored, so the two columns can never disagree with the value object. */
    public ScopeRef scope() {
        return new ScopeRef(scopeType, scopeId);
    }

    public UUID getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public UUID getRoleId() {
        return roleId;
    }

    public UUID getGrantedBy() {
        return grantedBy;
    }

    public Instant getGrantedAt() {
        return grantedAt;
    }

    /** Identity equality on the id. An unsaved grant has none, and so equals nothing but itself. */
    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        // getId(), not that.id: a Hibernate proxy is a subclass whose own field is never populated.
        return other instanceof RoleAssignment that && id != null && id.equals(that.getId());
    }

    /** Constant, because the id is null before flush and non-null after. */
    @Override
    public final int hashCode() {
        return RoleAssignment.class.hashCode();
    }

    @Override
    public String toString() {
        return "RoleAssignment[account=" + accountId + " role=" + roleId + " @ " + scope() + "]";
    }
}
