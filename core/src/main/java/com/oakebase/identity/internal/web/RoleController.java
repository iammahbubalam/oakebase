package com.oakebase.identity.internal.web;

import com.oakebase.identity.internal.service.RoleService;
import com.oakebase.identity.internal.service.command.SaveRoleCommand;
import com.oakebase.identity.internal.web.request.SaveRoleRequest;
import com.oakebase.identity.internal.web.view.RoleView;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * Roles — named sets of permissions.
 *
 * <p>Behind {@code ROLE_MANAGE}, which is separate from {@code ROLE_ASSIGN} by design: a branch
 * manager may hand out the roles that exist without being able to invent new ones. That is rule R1
 * of plan 02 §8, and the reason this controller and {@link AssignmentController} are separate.
 */
@RestController
@RequestMapping("/api/v1/roles")
class RoleController {

    private final RoleService roles;

    RoleController(RoleService roles) {
        this.roles = roles;
    }

    @GetMapping
    CursorPage<RoleView> list(@RequestParam UUID organizationId,
                              @RequestParam(required = false) String cursor,
                              @RequestParam(defaultValue = "50") int limit) {
        return roles.listActive(organizationId, cursor, limit).map(RoleView::of);
    }

    @GetMapping("/{id}")
    ResponseEntity<RoleView> get(@RequestParam UUID organizationId, @PathVariable UUID id) {
        return withETag(RoleView.of(roles.get(organizationId, id)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<RoleView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestParam UUID organizationId,
                                    @Valid @RequestBody SaveRoleRequest request) {
        UUID id = roles.create(idempotencyKey, organizationId, new SaveRoleCommand(
                request.code(), request.name(), request.description(), request.permissions())).body();

        RoleView created = RoleView.of(roles.get(organizationId, id));
        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/roles/{id}")
                        .buildAndExpand(id).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    /**
     * {@code If-Match} is required. A role is a permission set, and a lost update here silently
     * grants or withdraws access — the one place where "last write wins" is least acceptable.
     */
    @PutMapping("/{id}")
    ResponseEntity<RoleView> update(@RequestParam UUID organizationId, @PathVariable UUID id,
                                    @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false)
                                    String ifMatch,
                                    @Valid @RequestBody SaveRoleRequest request) {

        roles.update(organizationId, id, ETag.require(ifMatch), new SaveRoleCommand(
                request.code(), request.name(), request.description(), request.permissions()));

        return withETag(RoleView.of(roles.get(organizationId, id)));
    }

    /** Archive, not delete: a role that was ever assigned is part of the audit record. */
    @PostMapping("/{id}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> archive(@RequestParam UUID organizationId, @PathVariable UUID id) {
        roles.archive(organizationId, id);
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<RoleView> withETag(RoleView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
