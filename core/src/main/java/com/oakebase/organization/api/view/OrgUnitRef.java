package com.oakebase.organization.api.view;

import com.oakebase.shared.Code;

import java.util.UUID;

/** An org unit's id, code and name, for labelling. See {@link LocationRef}. */
public record OrgUnitRef(UUID id, Code code, String name) {
}
