package com.oakebase.identity.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module can be asked to do. Every module declares its own; none of them is imported by
 * {@code identity}, which learns the full set through {@link
 * com.oakebase.platform.api.security.PermissionCatalog} beans instead.
 *
 * <p>The split between {@link #ROLE_MANAGE} and {@link #ROLE_ASSIGN} is the load-bearing one, and
 * it is the first half of privilege-escalation prevention (plan 02 §8): being allowed to hand out
 * an existing role is not the same as being allowed to decide what roles contain. A branch manager
 * gets the second and never the first.
 */
public enum IdentityPermission implements Permission {

    USER_READ("IDENTITY.USER_READ",
            "View staff accounts and their role assignments."),

    USER_MANAGE("IDENTITY.USER_MANAGE",
            "Create staff accounts, reset passwords, disable and re-enable them."),

    ROLE_READ("IDENTITY.ROLE_READ",
            "View roles and the permissions they contain."),

    ROLE_MANAGE("IDENTITY.ROLE_MANAGE",
            "Create and edit roles — deciding what a role may do. Distinct from assigning one, "
                    + "and far more powerful."),

    ROLE_ASSIGN("IDENTITY.ROLE_ASSIGN",
            "Grant an existing role to a user within a scope. Cannot change what the role contains."),

    SESSION_REVOKE("IDENTITY.SESSION_REVOKE",
            "End another user's sessions — used when a device is lost or an account is suspected "
                    + "compromised.");

    // IDENTITY.AUDIT_READ was declared here and checked by nothing: no audit endpoint exists.
    // PermissionSyncService still wrote it to identity.permission as live, so an administrator
    // could build a role granting it, assign the role, and watch it do nothing — which is exactly
    // the failure RoleService.validatePermissions warns about ("a permission that silently does
    // not work is worse than one that is refused"). It comes back when the endpoint does.

    private final String code;
    private final String description;

    IdentityPermission(String code, String description) {
        this.code = code;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String description() {
        return description;
    }
}
