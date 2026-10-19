package com.oakebase.identity.internal.domain;

import com.oakebase.platform.api.security.Grant;

import java.util.Set;

/**
 * What an account <em>holds</em>, whether or not it can sign in right now (core plan 38).
 *
 * <p>Deliberately not a {@code CurrentUser}: that is what an account <em>may do this request</em>, and it is empty for a
 * disabled or locked account (revocation must be immediate). The question "may I administer this account" must not be
 * answered by that emptiness - a disabled super admin would then look powerless and could be re-enabled, or its password
 * reset, by anybody. So this is read from the assignments directly, every role included, active or not (an archived role
 * can be restored; an account must not become administrable by the accident of one being archived). The same holds for the
 * {@code superAdmin} flag.
 *
 * @param superAdmin holds the seeded system {@code SUPER_ADMIN} role - whatever the status of the role or the account
 * @param grants     every permission code with the scope it is held at
 */
public record AccountPrivileges(boolean superAdmin, Set<Grant> grants) {

    public AccountPrivileges {
        grants = Set.copyOf(grants);
    }

    public static AccountPrivileges none() {
        return new AccountPrivileges(false, Set.of());
    }
}
