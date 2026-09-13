package com.oakebase.platform.api.security;

import java.util.Objects;
import java.util.UUID;

/**
 * Who a verified token says the caller is — a realm and an id, and nothing else.
 *
 * <p>The realm is carried because the id alone is ambiguous: a staff account, a customer and a
 * supplier contact each live in their own table, and two of them could hold the same UUID without
 * being remotely the same principal. Resolving an id against the wrong realm is how a customer
 * ends up with a warehouse manager's grants.
 *
 * <p>Deliberately not a {@link CurrentUser}: this is what the <em>token</em> asserts, before any
 * lookup. Whether the account still exists, is still enabled, and what it may do are answered by a
 * {@link PrincipalResolver} against the database on every request.
 */
public record AuthenticatedPrincipal(PrincipalType type, UUID id) {

    public AuthenticatedPrincipal {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(id, "id");
    }
}
