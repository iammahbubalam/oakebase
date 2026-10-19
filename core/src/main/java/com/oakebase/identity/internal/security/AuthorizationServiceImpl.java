package com.oakebase.identity.internal.security;

import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.Permission;
import com.oakebase.platform.api.security.ScopeHierarchy;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The decision: does this caller hold this permission, here?
 *
 * <p>Both halves, always. A permission check without a scope check is a cross-location data leak, and
 * it is the specific hazard of a multi-location system: a manager who may adjust stock at their own
 * location must not be able to adjust it at another one by supplying a different id. There is
 * deliberately no {@code require(permission)} overload — the scope is a required argument, so the
 * check cannot be written wrongly by omission.
 *
 * <p><strong>Default deny at every step.</strong> No caller, unknown scope type, missing hierarchy,
 * no matching grant — each denies. No path turns absent information into permission.
 *
 * <p>It lives in {@code identity} because {@code identity} owns assignments; it is reached through
 * {@code platform.api.security} because nothing may import {@code identity}. That inversion is the
 * whole reason the contract sits where it does.
 *
 * <p>In {@code internal.security} rather than {@code internal.service}: it implements a published
 * contract and owns no transaction — it reads the caller out of the security context and asks a
 * {@code ScopeHierarchy}. Every module's implementations of a {@code platform.api.security}
 * contract sit in this package, so there is one place to look for them.
 */
@Service
class AuthorizationServiceImpl implements AuthorizationService {

    private static final Logger log = LoggerFactory.getLogger(AuthorizationServiceImpl.class);

    /** One implementation per scope type, supplied by whichever module owns that scope. */
    private final Map<ScopeType, ScopeHierarchy> hierarchies = new EnumMap<>(ScopeType.class);

    private final AuditLog audit;

    AuthorizationServiceImpl(List<ScopeHierarchy> providers, AuditLog audit) {
        this.audit = audit;
        for (ScopeHierarchy provider : providers) {
            for (ScopeType type : provider.handles()) {
                ScopeHierarchy clash = hierarchies.put(type, provider);
                if (clash != null) {
                    // Two modules claiming one scope type means one of them silently wins, and
                    // which one depends on bean ordering. Refuse to start instead.
                    throw new IllegalStateException(
                            "two ScopeHierarchy implementations claim " + type + ": "
                                    + clash.getClass().getName() + " and "
                                    + provider.getClass().getName());
                }
            }
        }
    }

    @Override
    public void require(Permission permission, ScopeRef scope) {
        if (!has(permission, scope)) {
            // Recorded, and recorded in its own transaction — this path throws, so an entry
            // written inside the caller's transaction would be rolled back with the refusal and
            // the log would contain every success and no attempt.
            CurrentUser denied = currentOrNull();
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", scope.id(),
                    java.util.Map.of(
                            "permission", permission.code(),
                            "scopeType", scope.type().name(),
                            "principal", denied == null ? "anonymous" : denied.id().toString()));
            // No detail about what was missing. The caller learns they may not, not how close they
            // came — and a scoped *read* is expected to turn this into a 404 rather than a 403,
            // because a 403 confirms the record exists (rule 15).
            throw new DomainException(CommonError.FORBIDDEN,
                    "You do not hold this permission in this scope.");
        }
    }

    @Override
    public boolean has(Permission permission, ScopeRef scope) {
        CurrentUser user = currentOrNull();
        if (user == null || permission == null || scope == null) {
            return false;
        }

        // The one bypass, and it is an explicit branch rather than a role holding every permission:
        // a role listing them all would silently miss a new module's permissions until someone
        // remembered to extend it, which is a privilege *gap* nobody would notice. Plan 02 §9.
        if (user.superAdmin()) {
            return true;
        }

        // Exact grant first, and only then the ancestors.
        //
        // ancestorsOf() is a database read for ORG_UNIT and LOCATION scopes — it asks the
        // organization module what contains the row. Computing it up front meant every
        // location-scoped check paid for that query even when the caller held
        // the permission at that exact scope, which is the common case for store staff. On the
        // paths ahead (a stock issue checks a location scope, and does so on every line) that is
        // one avoidable query per check.
        //
        // Set.of() is the "no ancestors" case, and it is not a shortcut: passing an empty set is
        // documented as normal and means only an exact grant can match.
        if (user.holds(permission, scope, Set.of())) {
            return true;
        }

        return user.holds(permission, scope, ancestorsOf(scope));
    }

    @Override
    public boolean hasCode(String permissionCode, ScopeRef scope) {
        if (permissionCode == null) {
            return false;
        }
        // A code carries no description here, and nothing downstream reads one — matching is by
        // code alone. Wrapping rather than looking the code up keeps this free of a database read
        // on a path that is already inside a permission check.
        return has(new CodeOnly(permissionCode), scope);
    }

    @Override
    public Set<String> permissionCodesAt(ScopeRef scope) {
        CurrentUser user = currentOrNull();
        if (user == null || scope == null) {
            return Set.of();
        }
        // One hierarchy lookup, however many codes are then compared against the result.
        Set<ScopeRef> ancestors = ancestorsOf(scope);
        Set<String> codes = new HashSet<>();
        for (var grant : user.grants()) {
            if (grant.scope().equals(scope) || ancestors.contains(grant.scope())) {
                codes.add(grant.permissionCode());
            }
        }
        return codes;
    }

    private record CodeOnly(String code) implements Permission {
        @Override
        public String description() {
            return code;
        }
    }

    @Override
    public CurrentUser current() {
        CurrentUser user = currentOrNull();
        if (user == null) {
            throw new DomainException(CommonError.UNAUTHENTICATED,
                    "This operation requires an authenticated caller.");
        }
        return user;
    }

    /**
     * Scopes that a grant at a higher level would satisfy. A grant at the organization covers its
     * org units and locations; a grant at an org unit or a location covers what lies beneath it.
     */
    private Set<ScopeRef> ancestorsOf(ScopeRef scope) {
        ScopeHierarchy hierarchy = hierarchies.get(scope.type());
        if (hierarchy == null) {
            // A scope type no module claims. Denying is the only safe reading: the alternative is
            // treating "we cannot work out where this sits" as "anywhere".
            log.warn("no ScopeHierarchy handles {} — denying", scope.type());
            return Set.of();
        }
        return new HashSet<>(hierarchy.ancestorsOf(scope));
    }

    private static CurrentUser currentOrNull() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return authentication.getPrincipal() instanceof CurrentUser user ? user : null;
    }
}
