package com.oakebase.platform.api.security;

import java.util.Objects;

/**
 * One thing a caller may do, in one place: a permission code and the scope it applies within.
 *
 * <p>The unit every principal resolves to, whichever realm they came from. Staff grants are read
 * from stored role assignments; customer and supplier grants are computed from the account itself.
 * That difference is why thousands of customers create no rows anywhere and need no administration,
 * while every module still asks the same question of all of them.
 *
 * <p>Holds the permission <strong>code</strong> rather than a {@link Permission}. The enum
 * constants live in the modules that declared them, and {@code identity} cannot import those — a
 * grant read from the database is a string until the module that owns it compares its own enum.
 */
public record Grant(String permissionCode, ScopeRef scope) {

    public Grant {
        Objects.requireNonNull(permissionCode, "permissionCode");
        Objects.requireNonNull(scope, "scope");
    }

    public static Grant of(Permission permission, ScopeRef scope) {
        return new Grant(permission.code(), scope);
    }

    public boolean isFor(Permission permission) {
        return permissionCode.equals(permission.code());
    }

    @Override
    public String toString() {
        return permissionCode + " @ " + scope;
    }
}
