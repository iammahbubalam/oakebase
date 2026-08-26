package com.oakebase.organization.internal.web;

import com.oakebase.organization.internal.web.request.CreateBranchRequest;
import com.oakebase.organization.internal.web.request.UpdateBranchRequest;
import com.oakebase.organization.internal.service.command.CreateBranchCommand;
import com.oakebase.organization.internal.service.command.UpdateBranchCommand;
import com.oakebase.organization.api.view.BranchView;
import com.oakebase.organization.internal.service.BranchService;
import com.oakebase.platform.api.web.ETag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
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
        return branches.findByOrganization(organizationId);
    }

    @GetMapping("/branches/{id}")
    ResponseEntity<BranchView> get(@PathVariable UUID id) {
        return withETag(branches.getById(id));
    }

    @PostMapping("/branches")
    ResponseEntity<BranchView> create(@Valid @RequestBody CreateBranchRequest request) {
        BranchView created = branches.create(new CreateBranchCommand(
                request.organizationId(), request.code(), request.name(),
                request.address(), request.phone(), request.email()));

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/branches/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/branches/{id}")
    ResponseEntity<BranchView> update(
            @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateBranchRequest request) {

        ETag.verify(ifMatch, branches.getById(id).version());

        return withETag(branches.update(id, new UpdateBranchCommand(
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
