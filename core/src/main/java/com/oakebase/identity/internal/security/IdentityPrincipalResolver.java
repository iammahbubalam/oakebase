package com.oakebase.identity.internal.security;

import com.oakebase.identity.internal.service.PrincipalLookup;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * This module's answer to "who is this, and what may they do" — for staff.
 *
 * <p>Lives here rather than in {@code internal.service} because it implements a
 * {@code platform.api.security} contract, which is what {@code internal.security} is for in every
 * module: {@code organization} puts its {@code ScopeHierarchy} in exactly the same place. The
 * transactional read it delegates to stays in {@code internal.service}, where rule 5 requires a
 * transaction boundary to be.
 *
 * <p>The split is not ceremony. This class owns one decision — <em>which population this resolver
 * answers for</em> — and {@link PrincipalLookup} owns the query. That is the seam {@code ecom}
 * extends later: it registers its own resolver for {@code CUSTOMER} and computes grants from the
 * customer's id rather than reading assignment rows, so fifty thousand customers create no rows and
 * need no administration. Neither resolver knows the other exists.
 *
 * <p>Runs on <strong>every authenticated request</strong>, which is the point. Packing grants into
 * the access token would be one fewer query and would mean a dismissed employee kept their
 * permissions until it expired. Reading them per request is what makes revocation immediate.
 */
@Component
class IdentityPrincipalResolver implements PrincipalResolver {

    private final PrincipalLookup lookup;

    IdentityPrincipalResolver(PrincipalLookup lookup) {
        this.lookup = lookup;
    }

    @Override
    public PrincipalType type() {
        return PrincipalType.STAFF;
    }

    /**
     * @return empty for an account that is unknown, disabled, locked or deleted — every one of
     *         which must deny. Absence is the answer; a resolver never throws to signal "no".
     */
    @Override
    public Optional<CurrentUser> resolve(UUID principalId) {
        return lookup.resolve(principalId);
    }
}
