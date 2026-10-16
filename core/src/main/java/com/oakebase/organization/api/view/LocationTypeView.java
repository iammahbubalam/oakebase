package com.oakebase.organization.api.view;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.UUID;

/**
 * @param organizationId null for a system type — seeded, read-only, visible to every company
 * @param capabilities   what a new location of this type starts with (copied; later edits to the type
 *                       never change locations that already exist)
 */
public record LocationTypeView(
        UUID id,
        @Nullable UUID organizationId,
        Code code,
        String name,
        Set<LocationCapability> capabilities,
        LifecycleStatus status,
        long version) {

    @JsonIgnore
    public boolean isSystem() {
        return organizationId == null;
    }
}
