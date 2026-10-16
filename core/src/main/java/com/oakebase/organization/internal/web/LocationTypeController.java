package com.oakebase.organization.internal.web;

import com.oakebase.organization.api.view.LocationTypeView;
import com.oakebase.organization.internal.service.LocationTypeService;
import com.oakebase.organization.internal.service.command.CreateLocationTypeCommand;
import com.oakebase.organization.internal.service.command.UpdateLocationTypeCommand;
import com.oakebase.organization.internal.web.request.CreateLocationTypeRequest;
import com.oakebase.organization.internal.web.request.UpdateLocationTypeRequest;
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

/**
 * HTTP for location types (core plan 25): the system types plus a company's own. System types are shared and
 * read-only. Conventions as {@link LocationController}.
 */
@RestController
@RequestMapping("/api/v1")
class LocationTypeController {

    private final LocationTypeService types;

    LocationTypeController(LocationTypeService types) {
        this.types = types;
    }

    @GetMapping("/organizations/{organizationId}/location-types")
    List<LocationTypeView> listByOrganization(@PathVariable UUID organizationId) {
        return types.listFor(organizationId);
    }

    @GetMapping("/location-types/{id}")
    ResponseEntity<LocationTypeView> get(@PathVariable UUID id) {
        return withETag(types.getById(id));
    }

    @PostMapping("/location-types")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<LocationTypeView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateLocationTypeRequest request) {
        LocationTypeView created = types.create(idempotencyKey, new CreateLocationTypeCommand(
                request.organizationId(), request.code(), request.name(), request.capabilities())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/location-types/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/location-types/{id}")
    ResponseEntity<LocationTypeView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateLocationTypeRequest request) {
        return withETag(types.update(id, ETag.require(ifMatch),
                new UpdateLocationTypeCommand(request.name(), request.capabilities())));
    }

    @PostMapping("/location-types/{id}/archive")
    ResponseEntity<LocationTypeView> archive(@PathVariable UUID id) {
        return withETag(types.archive(id));
    }

    @PostMapping("/location-types/{id}/activate")
    ResponseEntity<LocationTypeView> activate(@PathVariable UUID id) {
        return withETag(types.activate(id));
    }

    private static ResponseEntity<LocationTypeView> withETag(LocationTypeView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
