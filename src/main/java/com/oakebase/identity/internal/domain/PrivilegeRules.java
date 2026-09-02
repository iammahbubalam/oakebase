package com.oakebase.identity.internal.domain;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.CurrentUser;

import java.util.Set;
import java.util.UUID;

/**
 * The four rules that stop this module being used to escalate privilege.
 *
 * <p>Without them the following works, using nothing but permissions an ordinary administrator
 * legitimately holds:
 *
 * <pre>
 * holds ROLE_ASSIGN → creates a role containing every permission → assigns it to self → super admin
 * </pre>
 *
 * <p>They live in one class because they are one requirement, and because a rule enforced in two
 * services drifts: the third caller added later applies one of them and not the other. Plan 02 §8.
 *
 * <p>Static, and not a Spring bean. These are business rules over aggregates, not a collaborator
 * with state or a lifecycle — injecting them would suggest they could be swapped, and an
 * authorization rule that can be replaced by configuration is not a rule.
 *
 * <p><strong>What is deliberately not closed:</strong> two administrators colluding — A grants B,
 * B grants A. Preventing that needs an approval workflow, which is a product rather than a rule.
 * It is visible in the audit log, and stating it is better than implying a guarantee that does not
 * hold.
 */
public final class PrivilegeRules {

    private PrivilegeRules() {
    }

    /**
     * <strong>R2 — you cannot grant a permission you do not hold.</strong>
     *
     * <p>The rule that closes "create a god role": whatever the actor builds, its permissions must
     * be a subset of their own. A super admin passes by definition — their authority is a bypass
     * rather than a permission set, so a subset check against their (empty) codes would wrongly
     * refuse them everything.
     */
    public static void requireWithinActorPermissions(CurrentUser actor, Set<String> requested) {
        if (actor.superAdmin()) {
            return;
        }
        if (!actor.permissionCodes().containsAll(requested)) {
            // The message does not name which permission was missing. Told that, an actor could
            // enumerate the full permission set by probing one code at a time.
            throw new DomainException(IdentityError.ROLE_EXCEEDS_YOUR_PERMISSIONS,
                    "You cannot grant permissions you do not hold yourself.");
        }
    }

    /**
     * <strong>R4 — administration is not delegable.</strong>
     *
     * <p>Only a super admin may create or grant a role carrying {@code IDENTITY.*}. Otherwise an
     * administrator can build a role that hands out administration, and R2 would permit it as soon
     * as they held those permissions themselves.
     */
    public static void requireMayGrantIdentityPermissions(CurrentUser actor, Set<String> requested) {
        if (actor.superAdmin()) {
            return;
        }
        if (requested.stream().anyMatch(code -> code.startsWith("IDENTITY."))) {
            throw new DomainException(IdentityError.IDENTITY_PERMISSIONS_RESTRICTED,
                    "Only a super admin may grant IDENTITY permissions.");
        }
    }

    /** R4, applied to an existing role about to be assigned. */
    public static void requireMayAssign(CurrentUser actor, Role role) {
        if (actor.superAdmin()) {
            return;
        }
        if (role.grantsIdentityPermissions()) {
            throw new DomainException(IdentityError.IDENTITY_PERMISSIONS_RESTRICTED,
                    "Only a super admin may assign a role carrying IDENTITY permissions.");
        }
        // R2 again, at the moment of assignment. Checking only at creation would leave a window:
        // a role created by a more privileged administrator could otherwise be handed out by a
        // less privileged one, which grants exactly the permissions R2 exists to withhold.
        requireWithinActorPermissions(actor, role.getPermissionCodes());
    }

    /**
     * <strong>R3 — you cannot assign a role to yourself.</strong>
     *
     * <p>Closes self-escalation even where R2 permits the role to exist: holding {@code ROLE_ASSIGN}
     * at an organization would otherwise let someone widen their own scope, or add a role they were
     * never given. Another administrator must do it, which puts their name on it in the audit log.
     */
    public static void requireNotSelf(CurrentUser actor, UUID targetAccountId) {
        if (actor.id().equals(targetAccountId)) {
            throw new DomainException(IdentityError.CANNOT_ASSIGN_TO_SELF,
                    "You cannot assign a role to your own account.");
        }
    }
}
