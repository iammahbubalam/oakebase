package com.oakebase.platform.api.security;

import java.util.Objects;
import java.util.UUID;

/**
 * Where a grant applies: a {@link ScopeType} and the id of one thing of that type.
 *
 * <p>A type, not a string. {@code "warehouse:123"} scattered through the codebase is the failure
 * mode this exists to prevent — it parses at every call site, typos silently never match, and
 * "never matches" reads exactly like "correctly denied".
 *
 * <p>Factories rather than a public constructor, so a call site says what it means:
 *
 * <pre>{@code
 * authorization.require(InventoryPermission.ADJUST, ScopeRef.warehouse(warehouseId));
 * }</pre>
 *
 * <p>New scope types add a factory here and nothing else.
 */
public record ScopeRef(ScopeType type, UUID id) {

    public ScopeRef {
        Objects.requireNonNull(type, "scope type");
        Objects.requireNonNull(id, "scope id");
    }

    public static ScopeRef organization(UUID organizationId) {
        return new ScopeRef(ScopeType.ORGANIZATION, organizationId);
    }

    public static ScopeRef branch(UUID branchId) {
        return new ScopeRef(ScopeType.BRANCH, branchId);
    }

    public static ScopeRef warehouse(UUID warehouseId) {
        return new ScopeRef(ScopeType.WAREHOUSE, warehouseId);
    }

    public boolean isOfType(ScopeType candidate) {
        return type == candidate;
    }

    /** Rendered for logs and audit entries. Never parsed — {@link ScopeType} and the id are. */
    @Override
    public String toString() {
        return type + ":" + id;
    }
}
