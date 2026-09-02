package com.oakebase.identity.internal.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * @param permissions the complete set the role should grant, not a delta. An edit replaces rather
 *                    than merges, so two concurrent edits cannot combine into a role neither asked
 *                    for.
 * @param code        ignored on update — a role's code appears in audit entries, and changing it
 *                    would rewrite what those entries mean.
 */
public record SaveRoleRequest(
        @Size(max = 50) String code,
        @NotBlank @Size(max = 100) String name,
        @Size(max = 500) String description,
        @NotEmpty Set<String> permissions) {
}
