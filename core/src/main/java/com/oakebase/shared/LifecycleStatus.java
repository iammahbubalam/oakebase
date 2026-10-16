package com.oakebase.shared;

/**
 * Master-data lifecycle. Rows are archived, never deleted: a location that issued documents must
 * stay resolvable forever, or every document referencing it becomes unreadable.
 *
 * <p>Lives in {@code shared} rather than in one module, so that catalog, partner and organization
 * are not coupled to each other merely to agree on two words.
 *
 * <p>Stored as {@code varchar} with a {@code CHECK} constraint — never an ordinal, which would
 * silently corrupt every row the day someone reorders the enum.
 */
public enum LifecycleStatus {
    ACTIVE,
    ARCHIVED;

    public boolean isActive() {
        return this == ACTIVE;
    }
}
