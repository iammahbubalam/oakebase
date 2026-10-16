package com.oakebase.organization.internal.web;

import com.oakebase.organization.api.view.OrgUnitView;
import com.oakebase.organization.internal.service.OrgUnitService;
import com.oakebase.organization.internal.service.command.CreateOrgUnitCommand;
import com.oakebase.organization.internal.service.command.UpdateOrgUnitCommand;
import com.oakebase.organization.internal.web.request.CreateOrgUnitRequest;
import com.oakebase.organization.internal.web.request.UpdateOrgUnitRequest;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** HTTP for org units (core plan 25). Conventions as {@link LocationController}. */
@RestController
@RequestMapping("/api/v1")
class OrgUnitController {

    private final OrgUnitService orgUnits;

    OrgUnitController(OrgUnitService orgUnits) {
        this.orgUnits = orgUnits;
    }

    @GetMapping("/organizations/{organizationId}/org-units")
    List<OrgUnitView> listByOrganization(@PathVariable UUID organizationId) {
        return orgUnits.listFor(organizationId);
    }

    @GetMapping("/org-units/{id}")
    ResponseEntity<OrgUnitView> get(@PathVariable UUID id) {
        return withETag(orgUnits.getById(id));
    }

    @PostMapping("/org-units")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<OrgUnitView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrgUnitRequest request) {
        OrgUnitView created = orgUnits.create(idempotencyKey, new CreateOrgUnitCommand(
                request.organizationId(), request.code(), request.kind(), request.name(),
                request.parentOrgUnitId())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/org-units/{id}").buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/org-units/{id}")
    ResponseEntity<OrgUnitView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateOrgUnitRequest request) {
        return withETag(orgUnits.update(id, ETag.require(ifMatch),
                new UpdateOrgUnitCommand(request.kind(), request.name(), request.parentOrgUnitId())));
    }

    @PostMapping("/org-units/{id}/archive")
    ResponseEntity<OrgUnitView> archive(@PathVariable UUID id) {
        return withETag(orgUnits.archive(id));
    }

    @PostMapping("/org-units/{id}/activate")
    ResponseEntity<OrgUnitView> activate(@PathVariable UUID id) {
        return withETag(orgUnits.activate(id));
    }

    private static ResponseEntity<OrgUnitView> withETag(OrgUnitView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
