package com.oakebase.organization.internal.web;

import com.oakebase.organization.api.type.LocationCapability;
import com.oakebase.organization.api.view.LocationView;
import com.oakebase.organization.internal.service.LocationService;
import com.oakebase.organization.internal.service.command.CreateLocationCommand;
import com.oakebase.organization.internal.service.command.UpdateLocationCommand;
import com.oakebase.organization.internal.web.request.CreateLocationRequest;
import com.oakebase.organization.internal.web.request.UpdateLocationRequest;
import com.oakebase.platform.api.web.ETag;
import com.oakebase.shared.LifecycleStatus;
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

import java.util.List;
import java.util.UUID;

/**
 * HTTP for locations (core plan 25). Conventions as {@link OrganizationController}. The nested listing lives
 * under the organization because a location cannot exist without one; direct access stays flat.
 */
@RestController
@RequestMapping("/api/v1")
class LocationController {

    private final LocationService locations;

    LocationController(LocationService locations) {
        this.locations = locations;
    }

    @GetMapping("/organizations/{organizationId}/locations")
    List<LocationView> listByOrganization(
            @PathVariable UUID organizationId,
            @RequestParam(required = false) UUID locationTypeId,
            @RequestParam(required = false) LocationCapability capability,
            @RequestParam(required = false) UUID parentLocationId,
            @RequestParam(required = false) LifecycleStatus status,
            @RequestParam(required = false) String q) {
        return locations.listFor(organizationId, locationTypeId, capability, parentLocationId, status, q);
    }

    @GetMapping("/locations/{id}")
    ResponseEntity<LocationView> get(@PathVariable UUID id) {
        return withETag(locations.getById(id));
    }

    @PostMapping("/locations")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<LocationView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateLocationRequest request) {
        CreateLocationRequest.NewOrgUnitRequest unit = request.newOrgUnit();
        LocationView created = locations.create(idempotencyKey, new CreateLocationCommand(
                request.organizationId(), request.code(), request.name(), request.parentLocationId(),
                request.locationTypeId(), request.operatedByOrgUnitId(),
                unit == null ? null : new CreateLocationCommand.NewOrgUnit(
                        unit.kind(), unit.code(), unit.name(), unit.parentOrgUnitId()),
                request.capabilities(), request.address(), request.phone(), request.email())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/locations/{id}").buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/locations/{id}")
    ResponseEntity<LocationView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateLocationRequest request) {
        return withETag(locations.update(id, ETag.require(ifMatch), new UpdateLocationCommand(
                request.name(), request.address(), request.phone(), request.email(),
                request.parentLocationId(), request.locationTypeId(), request.operatedByOrgUnitId(),
                request.capabilities())));
    }

    @PostMapping("/locations/{id}/archive")
    ResponseEntity<LocationView> archive(@PathVariable UUID id) {
        return withETag(locations.archive(id));
    }

    @PostMapping("/locations/{id}/activate")
    ResponseEntity<LocationView> activate(@PathVariable UUID id) {
        return withETag(locations.activate(id));
    }

    private static ResponseEntity<LocationView> withETag(LocationView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
