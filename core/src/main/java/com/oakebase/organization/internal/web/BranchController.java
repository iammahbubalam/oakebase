package com.oakebase.organization.internal.web;

import com.oakebase.organization.api.view.BranchView;
import com.oakebase.organization.internal.service.BranchService;
import com.oakebase.organization.internal.service.command.CreateBranchCommand;
import com.oakebase.organization.internal.service.command.UpdateBranchCommand;
import com.oakebase.organization.internal.web.request.CreateBranchRequest;
import com.oakebase.organization.internal.web.request.UpdateBranchRequest;
import com.oakebase.platform.api.web.ETag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * HTTP for branches. See {@link OrganizationController} for the conventions; they are identical.
 *
 * <p>The nested listing lives on {@link OrganizationController}'s path
 * ({@code /organizations/{id}/branches}) because a branch cannot exist without an organization,
 * and the nested form says so. Direct access stays flat — an id lookup does not need the parent.
 */
@RestController
@RequestMapping("/api/v1")
class BranchController {

    private final BranchService branches;

    BranchController(BranchService branches) {
        this.branches = branches;
    }

    @GetMapping("/organizations/{organizationId}/branches")
    java.util.List<BranchView> listByOrganization(@PathVariable UUID organizationId) {
        return branches.listFor(organizationId);
    }

    @GetMapping("/branches/{id}")
    ResponseEntity<BranchView> get(@PathVariable UUID id) {
        return withETag(branches.getById(id));
    }

    @PostMapping("/branches")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<BranchView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateBranchRequest request) {
        BranchView created = branches.create(idempotencyKey, new CreateBranchCommand(
                request.organizationId(), request.code(), request.name(),
                request.address(), request.phone(), request.email())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/branches/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/branches/{id}")
    ResponseEntity<BranchView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateBranchRequest request) {

        return withETag(branches.update(id, ETag.require(ifMatch), new UpdateBranchCommand(
                request.name(), request.address(), request.phone(), request.email())));
    }

    @PostMapping("/branches/{id}/archive")
    ResponseEntity<BranchView> archive(@PathVariable UUID id) {
        return withETag(branches.archive(id));
    }

    @PostMapping("/branches/{id}/activate")
    ResponseEntity<BranchView> activate(@PathVariable UUID id) {
        return withETag(branches.activate(id));
    }

    private static ResponseEntity<BranchView> withETag(BranchView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
