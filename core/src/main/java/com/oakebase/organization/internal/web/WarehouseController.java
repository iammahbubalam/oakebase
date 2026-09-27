package com.oakebase.organization.internal.web;

import com.oakebase.organization.api.view.WarehouseView;
import com.oakebase.organization.internal.service.WarehouseService;
import com.oakebase.organization.internal.service.command.CreateWarehouseCommand;
import com.oakebase.organization.internal.service.command.UpdateWarehouseCommand;
import com.oakebase.organization.internal.web.request.CreateWarehouseRequest;
import com.oakebase.organization.internal.web.request.UpdateWarehouseRequest;
import com.oakebase.platform.api.web.ETag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** HTTP for warehouses. Conventions as in {@link OrganizationController}. */
@RestController
@RequestMapping("/api/v1")
class WarehouseController {

    private final WarehouseService warehouses;

    WarehouseController(WarehouseService warehouses) {
        this.warehouses = warehouses;
    }

    @GetMapping("/organizations/{organizationId}/warehouses")
    List<WarehouseView> listByOrganization(@PathVariable UUID organizationId) {
        return warehouses.listFor(organizationId);
    }

    @GetMapping("/warehouses/{id}")
    ResponseEntity<WarehouseView> get(@PathVariable UUID id) {
        return withETag(warehouses.getById(id));
    }

    @PostMapping("/warehouses")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<WarehouseView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateWarehouseRequest request) {

        WarehouseView created = warehouses.create(idempotencyKey, new CreateWarehouseCommand(
                request.organizationId(), request.code(), request.name(),
                request.typeOrDefault(), request.allowNegativeOrDefault())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/warehouses/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/warehouses/{id}")
    ResponseEntity<WarehouseView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateWarehouseRequest request) {

        return withETag(warehouses.update(id, ETag.require(ifMatch), new UpdateWarehouseCommand(
                request.name(), request.typeOrDefault(), request.allowNegativeOrDefault())));
    }

    @PostMapping("/warehouses/{id}/archive")
    ResponseEntity<WarehouseView> archive(@PathVariable UUID id) {
        return withETag(warehouses.archive(id));
    }

    @PostMapping("/warehouses/{id}/activate")
    ResponseEntity<WarehouseView> activate(@PathVariable UUID id) {
        return withETag(warehouses.activate(id));
    }

    private static ResponseEntity<WarehouseView> withETag(WarehouseView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
