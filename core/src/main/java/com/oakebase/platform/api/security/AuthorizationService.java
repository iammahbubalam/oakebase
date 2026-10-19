package com.oakebase.platform.api.security;

import java.util.Set;

/**
 * The authorization question, asked the same way by every module.
 *
 * <p>Called from the application service, never from a controller. A controller-level check —
 * {@code @PreAuthorize} or a filter — only sees HTTP, and silently exempts scheduled jobs, event
 * handlers and import routines. The service is the one place every caller passes through.
 *
 * <pre>{@code
 * @Transactional
 * public void adjust(AdjustStockCommand command) {
 *     authorization.require(InventoryPermission.ADJUST, ScopeRef.location(command.locationId()));
 *     ...
 * }
 * }</pre>
 */
public interface AuthorizationService {

    /**
     * Permits the operation, or throws.
     *
     * <p><strong>There is deliberately no {@code require(Permission)} overload.</strong> A
     * permission check without a scope check is how a user in one location reads another's data, and
     * how one supplier reads another's statement. Requiring the argument makes that call impossible
     * to write rather than merely discouraged — the most important line in this package.
     *
     * <p>Throws rather than returning a boolean for the same reason: a forgotten {@code if} around
     * a boolean is a silent bypass, while a forgotten {@code require} is a missing line that review
     * and tests catch.
     *
     * @throws com.oakebase.platform.api.error.DomainException with a
     *         {@code FORBIDDEN} problem when the caller lacks the grant, or
     *         {@code UNAUTHENTICATED} when there is no caller at all
     */
    void require(Permission permission, ScopeRef scope);

    /**
     * The same decision as a boolean, for shaping a response rather than guarding an operation —
     * hiding a total a caller may not see, or omitting a field.
     *
     * <p>Never use this to guard a state change. {@link #require} exists for that, and the
     * difference is deliberate.
     */
    boolean has(Permission permission, ScopeRef scope);

    /**
     * As {@link #has(Permission, ScopeRef)}, but for a permission known only by its code.
     *
     * <p>Needed where the permissions in play arrive as strings rather than enum constants — a
     * role's contents, which are whatever an administrator selected. The typed overload is the one
     * to use everywhere else: it cannot be called with a code that no module declares.
     */
    boolean hasCode(String permissionCode, ScopeRef scope);

    /**
     * The permission codes the caller holds <em>at</em> this scope: granted on it exactly, or on a scope that contains it.
     *
     * <p>For asking about many codes at one scope - "does the caller hold everything this account holds?" - at the price of
     * <strong>one</strong> hierarchy lookup instead of one per code ({@link #hasCode} resolves the scope's ancestors every time
     * the exact grant misses; a page of accounts multiplied that into thousands of queries, found in the audit of core plan 38).
     *
     * <p>Not a guard, and it does not know the super-admin bypass: a super admin holds every permission, which no list can
     * say. Ask {@code current().superAdmin()} first. Empty when nobody is signed in.
     */
    Set<String> permissionCodesAt(ScopeRef scope);

    /**
     * @throws com.oakebase.platform.api.error.DomainException if unauthenticated —
     *         never null, so a caller cannot forget the check
     */
    CurrentUser current();
}
