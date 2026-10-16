package com.oakebase.organization.api.view;

import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** @param kind a free label (REGION, AREA, DEPARTMENT…) — no rule reads it (rule 20). */
public record OrgUnitView(
        UUID id,
        UUID organizationId,
        @Nullable UUID parentOrgUnitId,
        String kind,
        Code code,
        String name,
        LifecycleStatus status,
        long version) {
}
