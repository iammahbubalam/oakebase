package com.oakebase.identity.internal.web;

import com.oakebase.identity.internal.service.UserService;
import com.oakebase.identity.internal.service.command.CreateUserCommand;
import com.oakebase.identity.internal.web.request.ChangePasswordRequest;
import com.oakebase.identity.internal.web.request.CreateUserRequest;
import com.oakebase.identity.internal.web.view.UserView;
import com.oakebase.platform.api.web.CursorPage;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * Staff accounts.
 *
 * <p>{@code organizationId} is a required parameter on every operation because it is the scope the
 * caller's authority is checked against. Making it implicit — "the caller's organization" — would
 * mean an account spanning two organizations silently acts in whichever the server picked.
 *
 * <p>Enabling and disabling are commands, not a status field: {@code POST /users/{id}/disable}
 * rather than a {@code PATCH} that sets {@code status}. A state transition has rules; a field
 * assignment does not, and modelling it as one is how those rules end up in a controller.
 */
@RestController
@RequestMapping("/api/v1/users")
class UserController {

    private final UserService users;

    UserController(UserService users) {
        this.users = users;
    }

    /**
     * @param limit page size, default 50, capped at 200 however large it is sent — the shared
     *              cursor convention (core plan 18); {@code cursor} is the previous page's
     *              {@code nextCursor}.
     */
    @GetMapping
    CursorPage<UserView> list(@RequestParam UUID organizationId,
                              @RequestParam(required = false) String q,
                              @RequestParam(required = false) String cursor,
                              @RequestParam(defaultValue = "50") int limit) {
        return users.list(organizationId, q, cursor, limit).map(entry -> UserView.of(entry.account(), entry.manageable()));
    }

    @GetMapping("/{id}")
    UserView get(@RequestParam UUID organizationId, @PathVariable UUID id) {
        UserService.Entry entry = users.get(organizationId, id);
        return UserView.of(entry.account(), entry.manageable());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<UserView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestParam UUID organizationId,
                                    @Valid @RequestBody CreateUserRequest request) {
        UserView created = users.create(idempotencyKey, organizationId, new CreateUserCommand(
                request.username(), request.password(), request.displayName()), UserView.class,
                account -> UserView.of(account, true)).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/users/{id}")
                        .buildAndExpand(created.id()).toUri())
                .body(created);
    }

    /** Also ends every session the account has — see {@code UserService.changePassword}. */
    @PostMapping("/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> changePassword(@RequestParam UUID organizationId, @PathVariable UUID id,
                                        @Valid @RequestBody ChangePasswordRequest request) {
        users.changePassword(organizationId, id, request.password());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/disable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> disable(@RequestParam UUID organizationId, @PathVariable UUID id) {
        users.disable(organizationId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/enable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> enable(@RequestParam UUID organizationId, @PathVariable UUID id) {
        users.enable(organizationId, id);
        return ResponseEntity.noContent().build();
    }
}
