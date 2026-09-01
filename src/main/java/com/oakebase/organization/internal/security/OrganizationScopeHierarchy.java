package com.oakebase.organization.internal.security;

import com.oakebase.organization.internal.persistence.BranchRepository;
import com.oakebase.organization.internal.persistence.WarehouseRepository;
import com.oakebase.platform.api.security.ScopeHierarchy;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Answers "what contains this?" for the three structural scopes, so a grant at a wider scope can
 * cover a narrower target.
 *
 * <p>Lives here rather than in {@code identity} because only this module knows the shape of the
 * organization tree, and {@code identity} may not import it — that dependency would be a cycle,
 * and the boundary test fails the build on cycles. {@code identity} asks through
 * {@link ScopeHierarchy} and never learns what a branch is.
 *
 * <p>The tree is deliberately shallow:
 *
 * <pre>
 *   organization
 *     ├── branch       ancestors: [organization]
 *     └── warehouse    ancestors: [organization]
 * </pre>
 *
 * <p><strong>Branch and warehouse are siblings.</strong> A branch does not contain warehouses — a
 * central distribution centre supplies several branches and belongs to none of them. So a branch
 * manager does not implicitly gain any warehouse; reaching one takes an explicit warehouse grant
 * or organization scope. Stricter than a hierarchy would be, and it falls out of the model rather
 * than needing a rule.
 *
 * <p>Adding a scope type does not change this class. The module that owns the new concept — a
 * partner portal, the storefront — contributes its own implementation, and Spring dispatches on
 * {@link #handles()}.
 */
@Component
class OrganizationScopeHierarchy implements ScopeHierarchy {

    private static final Set<ScopeType> HANDLED =
            Set.of(ScopeType.ORGANIZATION, ScopeType.BRANCH, ScopeType.WAREHOUSE);

    private final BranchRepository branches;
    private final WarehouseRepository warehouses;

    OrganizationScopeHierarchy(BranchRepository branches, WarehouseRepository warehouses) {
        this.branches = branches;
        this.warehouses = warehouses;
    }

    @Override
    public Set<ScopeType> handles() {
        return HANDLED;
    }

    /**
     * {@inheritDoc}
     *
     * <p><strong>Not {@code @Transactional}.</strong> This runs on the authorization path, before
     * the operation it is authorising has decided to do anything, and it makes exactly one
     * repository call — which Spring Data already wraps in its own read-only transaction. Opening
     * one here would also put a transaction boundary outside {@code internal.service}, which the
     * boundary test forbids for good reason: the transaction is the application service's to own.
     *
     * <p>An unknown, deleted or foreign-typed scope resolves to <strong>no ancestors</strong>, so
     * only an exact grant can match it. Every unhappy path narrows access; none widens it.
     */
    @Override
    public List<ScopeRef> ancestorsOf(ScopeRef scope) {
        if (scope == null) {
            return List.of();
        }
        return switch (scope.type()) {
            // Already the outermost scope. Nothing contains an organization.
            case ORGANIZATION -> List.of();
            case BRANCH -> owningOrganization(branches.findOrganizationIdById(scope.id()));
            case WAREHOUSE -> owningOrganization(warehouses.findOrganizationIdById(scope.id()));
        };
    }

    /**
     * A missing owner means the branch or warehouse does not exist, which is indistinguishable
     * from a caller guessing an id — and both must deny.
     */
    private static List<ScopeRef> owningOrganization(Optional<UUID> organizationId) {
        return organizationId.map(id -> List.of(ScopeRef.organization(id))).orElseGet(List::of);
    }
}
