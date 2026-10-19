package com.oakebase.identity.internal.domain;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;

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
     * <strong>R2, at a place.</strong> You cannot grant, <em>at this scope</em>, a permission you
     * do not hold at this scope.
     *
     * <p>{@link CurrentUser#permissionCodes()} is documented as "every distinct permission code
     * held, in any scope", and the flat {@code containsAll} above compares against exactly that.
     * So an actor holding {@code ROLE_ASSIGN} across the organization and {@code INVENTORY.ADJUST}
     * at their own warehouse could assign an {@code INVENTORY.ADJUST} role at <em>any</em>
     * warehouse in the organization — handing out a power they do not have there and could not
     * exercise themselves. The rule reads "you cannot grant a permission you do not hold"; flat, it
     * enforced "…that you do not hold somewhere", which is a different sentence.
     *
     * <p>Kept alongside the flat version rather than replacing it, because the two guard different
     * moments. Creating or editing a role grants nothing — a role with no assignment is an inert
     * list — so the flat check is the right one there. Assignment is where the permission acquires
     * a location, and that is where the location has to be checked.
     *
     * <p>Asked through {@link AuthorizationService#hasCode} rather than by inspecting the grant set
     * here, so scope inheritance is applied exactly as it is on every other check — an
     * organization-level grant still covers a branch inside it — instead of being reimplemented
     * and drifting.
     */
    public static void requireHeldAtScope(AuthorizationService authorization, CurrentUser actor,
                                          Set<String> requested, ScopeRef scope) {
        if (actor.superAdmin()) {
            return;
        }
        boolean allHeldHere = requested.stream()
                .allMatch(code -> authorization.hasCode(code, scope));

        if (!allHeldHere) {
            // Silent about which code failed, for the reason given above: naming it turns a
            // refusal into a probe for the actor's own permission set, one request at a time.
            throw new DomainException(IdentityError.ROLE_EXCEEDS_YOUR_PERMISSIONS,
                    "You do not hold every permission this role carries within that scope, "
                            + "so you cannot grant it there.");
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

    /**
     * R4, applied to an existing role about to be assigned.
     *
     * @param scope where the role is about to take effect. Every permission it carries is checked
     *              against this scope, not against the actor's reach in general.
     */
    public static void requireMayAssign(AuthorizationService authorization, CurrentUser actor,
                                        Role role, ScopeRef scope) {
        if (actor.superAdmin()) {
            return;
        }
        // A platform-wide role — today, only SUPER_ADMIN — holds no permission rows: PrincipalLookup
        // grants its bypass by role code, not by anything in role_permission. That made it invisible
        // to every check below: grantsIdentityPermissions() streams permission codes for an
        // IDENTITY. prefix and found none; requireHeldAtScope's allMatch ran over an empty set and
        // was vacuously true. Any actor holding ROLE_ASSIGN anywhere could grant SUPER_ADMIN to a
        // third party — full bypass, from a permission that grants nothing more than the ability to
        // assign an ordinary role. Proved by a temporary test: an actor holding only ROLE_ASSIGN
        // assigned SUPER_ADMIN to an accomplice with no exception thrown.
        //
        // Checked via isPlatformWide(), not isSystemRole(). The first fix used isSystemRole(),
        // which was coincidentally correct — today the only platform-wide role is also the only
        // seeded one — but asked the wrong question. system_role means immutable and seeded
        // (requireEditable() is what it actually protects); whether a role needs a super admin to
        // assign it is a question about scope, not provenance. A database CHECK keeps the two in
        // agreement, so this is a correction, not a behaviour change: the protection stays
        // continuous, the mechanism now names the property that actually matters.
        if (role.isPlatformWide()) {
            throw new DomainException(IdentityError.IDENTITY_PERMISSIONS_RESTRICTED,
                    "Only a super admin may assign a platform-wide role.");
        }
        if (role.grantsIdentityPermissions()) {
            throw new DomainException(IdentityError.IDENTITY_PERMISSIONS_RESTRICTED,
                    "Only a super admin may assign a role carrying IDENTITY permissions.");
        }
        // R2 again, at the moment of assignment. Checking only at creation would leave a window:
        // a role created by a more privileged administrator could otherwise be handed out by a
        // less privileged one, which grants exactly the permissions R2 exists to withhold.
        requireHeldAtScope(authorization, actor, role.getPermissionCodes(), scope);
    }

    /**
     * <strong>R5 — you may administer an account only if you dominate it</strong> (core plan 38).
     *
     * <p>R1-R4 stop a person handing out powers they do not hold. They said nothing about <em>whom</em> they may act on, and
     * the gap was total: anyone holding {@code USER_MANAGE} could reset the password of an account that held far more than
     * they did - then sign in as it. Proved on 2026-10-20 against the super admin (reset, disable, end sessions, strip its
     * role) and against a more privileged administrator (a clerk with only {@code USER_MANAGE} took the account over).
     *
     * <p>The rule is the same shape as R2, turned toward the target: every permission the target holds, at the scope it
     * holds it, must also be held by the actor there. A super admin dominates everyone; nobody else dominates a super admin
     * (whose power is the bypass, not a list). Two administrators of equal power may administer each other - collusion
     * between equals is the residual risk this class already states, and the audit log shows it.
     *
     * <p>{@code heldAt} answers "which permission codes does the actor hold at this scope", with scope inheritance exactly as on
     * every other check (an organization-level grant covers a target's location-level grants, never the other way round) -
     * {@link AuthorizationService#permissionCodesAt}. A function rather than the service so a caller judging a whole page can
     * memoise it per scope: the cost is one hierarchy lookup per <em>distinct scope</em>, not per account and permission.
     */
    public static boolean mayAdminister(CurrentUser actor, AccountPrivileges target,
                                        java.util.function.Function<ScopeRef, java.util.Set<String>> heldAt) {
        if (actor.superAdmin()) {
            return true;
        }
        if (target.superAdmin()) {
            return false;
        }
        return target.grants().stream()
                .allMatch(grant -> heldAt.apply(grant.scope()).contains(grant.permissionCode()));
    }

    /**
     * <strong>R6 — a super admin is invisible to everyone but another super admin.</strong> Its existence, username and power
     * are not an organization administrator's business, and a refusal that names it ("you may not touch the owner") would
     * confirm what the answer must not: a not-found, like an id that never existed (rule 16).
     */
    public static boolean mayDiscover(CurrentUser actor, AccountPrivileges target) {
        return actor.superAdmin() || !target.superAdmin();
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
