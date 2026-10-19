package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.AccountPrivileges;
import com.oakebase.identity.internal.domain.PrivilegeRules;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * "Whom may the caller touch?" for the identity services (core plan 38) - the question R1-R4 never asked.
 *
 * <p>Loads what the target accounts <em>hold</em> ({@link PrincipalLookup#privilegesOf}, which ignores whether they can sign in)
 * and applies {@link PrivilegeRules#mayAdminister} (R5) and {@link PrivilegeRules#mayDiscover} (R6). Not transactional itself:
 * it joins the calling service's transaction. A refused attempt to <em>change</em> something is audited
 * ({@code SECURITY.ADMINISTER_REFUSED}) - the audit writer commits on its own, so the entry survives the exception that rolls
 * the request back; an attack on the owner's account is exactly what the log is for. A refused <em>read</em> (an id that is
 * hidden from the caller) is not: every unknown id would otherwise append a row to an append-only table.
 *
 * <p>A super admin dominates and discovers everyone, so none of these touches the database for one: the answer is always yes.
 * For everyone else the cost is two queries for the targets, plus one hierarchy lookup per <em>distinct scope</em> they hold
 * something at ({@link AuthorizationService#permissionCodesAt}) - never one per account and permission, which is what the first
 * version cost (a page of 42 accounts took 400 statements).
 */
@Component
class AccountAccess {

    private final PrincipalLookup principals;
    private final AuthorizationService authorization;
    private final AuditLog audit;

    AccountAccess(PrincipalLookup principals, AuthorizationService authorization, AuditLog audit) {
        this.principals = principals;
        this.authorization = authorization;
        this.audit = audit;
    }

    /** R6, for a read: a super admin is "no such account" to everyone but another super admin. Not audited. */
    void requireDiscoverable(UUID accountId) {
        CurrentUser actor = authorization.current();
        if (actor.superAdmin()) {
            return;
        }
        if (!PrivilegeRules.mayDiscover(actor, privilegesOf(accountId))) {
            throw notFound(accountId);
        }
    }

    /** R6, for an attempt to change something (granting it a role): the same not-found, but the attempt is on record. */
    void requireDiscoverableForChange(UUID accountId, String action) {
        CurrentUser actor = authorization.current();
        if (actor.superAdmin()) {
            return;
        }
        if (!PrivilegeRules.mayDiscover(actor, privilegesOf(accountId))) {
            auditRefusal(actor, accountId, action);
            throw notFound(accountId);
        }
    }

    /**
     * R6 and R5 for one account, in one lookup: not found when it is hidden from the caller, otherwise whether the caller may
     * administer it - what a screen shows as {@code manageable}.
     */
    boolean manageableOrNotFound(UUID accountId) {
        CurrentUser actor = authorization.current();
        if (actor.superAdmin()) {
            return true;
        }
        AccountPrivileges target = privilegesOf(accountId);
        if (!PrivilegeRules.mayDiscover(actor, target)) {
            throw notFound(accountId);
        }
        return PrivilegeRules.mayAdminister(actor, target, heldAt());
    }

    /** R5: the caller must dominate the account, or it is "no such account" (rule 16). {@code action} names what was tried. */
    void requireMayAdminister(UUID accountId, String action) {
        if (!mayAdminister(accountId, action)) {
            throw notFound(accountId);
        }
    }

    /** R5 as a question, auditing a refusal; for callers that answer with a different not-found (revoking an assignment). */
    boolean mayAdminister(UUID accountId, String action) {
        CurrentUser actor = authorization.current();
        if (actor.superAdmin()) {
            return true;
        }
        if (PrivilegeRules.mayAdminister(actor, privilegesOf(accountId), heldAt())) {
            return true;
        }
        auditRefusal(actor, accountId, action);
        return false;
    }

    /** Which of these accounts the caller may administer - for a whole page, for the {@code manageable} flag. */
    Set<UUID> administrableAmong(Collection<UUID> accountIds) {
        CurrentUser actor = authorization.current();
        if (actor.superAdmin()) {
            return new HashSet<>(accountIds);
        }
        Map<UUID, AccountPrivileges> held = principals.privilegesOf(accountIds);
        Function<ScopeRef, Set<String>> heldAt = heldAt();   // shared by the whole page: each scope is looked up once
        Set<UUID> allowed = new HashSet<>();
        held.forEach((id, privileges) -> {
            if (PrivilegeRules.mayAdminister(actor, privileges, heldAt)) {
                allowed.add(id);
            }
        });
        return allowed;
    }

    /**
     * Which of these accounts the caller must not learn exist (super admins, for anyone who is not one) - to blank an id that
     * would otherwise name them, such as the granter of a role.
     */
    Set<UUID> hiddenAmong(Collection<UUID> accountIds) {
        if (accountIds.isEmpty() || authorization.current().superAdmin()) {
            return Set.of();
        }
        return principals.privilegesOf(accountIds).entrySet().stream()
                .filter(entry -> entry.getValue().superAdmin())
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    /** The actor's permission codes per scope, remembered for the life of one judgement (a request, or a page of them). */
    private Function<ScopeRef, Set<String>> heldAt() {
        Map<ScopeRef, Set<String>> remembered = new HashMap<>();
        return scope -> remembered.computeIfAbsent(scope, authorization::permissionCodesAt);
    }

    /** Records a refusal the caller decided on itself (a rule of its own that is not R5 or R6). */
    void recordRefusal(UUID accountId, String action) {
        auditRefusal(authorization.current(), accountId, action);
    }

    private void auditRefusal(CurrentUser actor, UUID accountId, String action) {
        audit.record("SECURITY.ADMINISTER_REFUSED", "ACCOUNT", accountId, Map.of(
                "action", action, "actor", actor.id().toString()));
    }

    private AccountPrivileges privilegesOf(UUID accountId) {
        return principals.privilegesOf(Set.of(accountId)).getOrDefault(accountId, AccountPrivileges.none());
    }

    private static DomainException notFound(UUID accountId) {
        return new DomainException(IdentityError.ACCOUNT_NOT_FOUND, "No account with id " + accountId + ".");
    }
}
