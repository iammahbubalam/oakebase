package com.oakebase.organization.api.view;

import com.oakebase.shared.Code;

import java.util.UUID;

/**
 * A location's id, code and name — enough to label a reference on a document or a list row without a
 * lookup per row. The <strong>current</strong> code and name, for display: not a snapshot.
 */
public record LocationRef(UUID id, Code code, String name) {
}
