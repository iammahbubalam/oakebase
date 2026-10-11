package com.oakebase.identity.internal.web;

import com.oakebase.identity.internal.service.UserService;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.Grant;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Who the caller is, and what they may do.
 *
 * <p>The endpoint a frontend calls once after signing in, to decide which menu items and buttons to
 * render. It is a <strong>convenience, not a control</strong>: every permission it reports is
 * checked again in the application service when the operation is actually attempted. A client that
 * ignored this and called a forbidden endpoint anyway would still be refused — which is the only
 * safe relationship between a UI and an authorization system.
 *
 * <p>Grants are returned with their scopes rather than as a flat list of permission codes. A flat
 * list would answer "may I adjust stock?" when the real question is always "may I adjust stock
 * <em>here</em>", and a UI built on the flat answer shows buttons that fail when pressed.
 */
@RestController
@RequestMapping("/api/v1/me")
class MeController {

    private final AuthorizationService authorization;
    private final UserService users;
    private final OrganizationQuery organizations;

    MeController(AuthorizationService authorization, UserService users, OrganizationQuery organizations) {
        this.authorization = authorization;
        this.users = users;
        this.organizations = organizations;
    }

    @GetMapping
    MeView me() {
        CurrentUser user = authorization.current();

        List<GrantView> grants = user.grants().stream()
                .sorted(Comparator.comparing((Grant grant) -> grant.permissionCode())
                        .thenComparing(grant -> grant.scope().id()))
                .map(grant -> new GrantView(grant.permissionCode(), grant.scope().type(),
                        grant.scope().id()))
                .toList();

        OrganizationRef organization = users.ownOrganizationId()
                .flatMap(organizations::findById)
                .map(o -> new OrganizationRef(o.id(), o.code(), o.name(), o.timezone().getId(), o.baseCurrency()))
                .orElse(null);

        return new MeView(user.id(), user.type(), user.displayName(), user.superAdmin(),
                organization, grants, user.permissionCodes());
    }

    /**
     * @param superAdmin when true the caller bypasses every permission check, so {@code grants}
     *                   will be empty and a UI must not read that as "may do nothing". The flag is
     *                   the answer, not the list.
     * @param organization the organization the caller's own account belongs to — the id every
     *                     organization-scoped request needs, even for a user whose grants are all
     *                     at one warehouse and who therefore sees no organization in
     *                     {@code GET /organizations} (plan 18, G). {@code null} for a customer.
     * @param permissions the flat set, for the common case of showing or hiding a whole section.
     *                    Scope-blind by nature — see the class comment.
     */
    record MeView(UUID id, PrincipalType type, String displayName, boolean superAdmin,
                  @Nullable OrganizationRef organization, List<GrantView> grants, Set<String> permissions) {
    }

    /**
     * Enough to show and to send: the id, code and name for a header, and the two facts every date
     * and amount on screen needs — the organization's timezone (IANA id, e.g. {@code Asia/Dhaka})
     * and base currency (ISO 4217). Knowing where you work needs no permission (shared board F-002).
     */
    record OrganizationRef(UUID id, Code code, String name, String timezone, String baseCurrency) {
    }

    record GrantView(String permission, ScopeType scopeType, UUID scopeId) {
    }
}
