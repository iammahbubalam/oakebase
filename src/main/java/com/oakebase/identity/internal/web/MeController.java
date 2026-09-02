package com.oakebase.identity.internal.web;

import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.Grant;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeType;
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

    MeController(AuthorizationService authorization) {
        this.authorization = authorization;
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

        return new MeView(user.id(), user.type(), user.displayName(), user.superAdmin(),
                grants, user.permissionCodes());
    }

    /**
     * @param superAdmin when true the caller bypasses every permission check, so {@code grants}
     *                   will be empty and a UI must not read that as "may do nothing". The flag is
     *                   the answer, not the list.
     * @param permissions the flat set, for the common case of showing or hiding a whole section.
     *                    Scope-blind by nature — see the class comment.
     */
    record MeView(UUID id, PrincipalType type, String displayName, boolean superAdmin,
                  List<GrantView> grants, Set<String> permissions) {
    }

    record GrantView(String permission, ScopeType scopeType, UUID scopeId) {
    }
}
