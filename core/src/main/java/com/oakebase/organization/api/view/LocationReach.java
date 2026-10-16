package com.oakebase.organization.api.view;

import java.util.Set;
import java.util.UUID;

/**
 * The locations a set of grants reaches: every location of the organization, or a specific set.
 *
 * <p>Explicit rather than a nullable set, so "everything" cannot be mistaken for "nothing" by a caller
 * that forgets the null check.
 */
public record LocationReach(boolean all, Set<UUID> ids) {

    public static final LocationReach EVERYTHING = new LocationReach(true, Set.of());

    public static LocationReach of(Set<UUID> ids) {
        return new LocationReach(false, Set.copyOf(ids));
    }

    public boolean contains(UUID locationId) {
        return all || ids.contains(locationId);
    }

    public boolean isEmpty() {
        return !all && ids.isEmpty();
    }
}
