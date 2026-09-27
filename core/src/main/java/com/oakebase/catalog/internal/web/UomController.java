package com.oakebase.catalog.internal.web;

import com.oakebase.catalog.api.view.UomView;
import com.oakebase.catalog.internal.service.UomService;
import com.oakebase.catalog.internal.service.command.CreateUomCommand;
import com.oakebase.catalog.internal.service.command.UpdateUomCommand;
import com.oakebase.catalog.internal.web.request.CreateUomRequest;
import com.oakebase.catalog.internal.web.request.UpdateUomRequest;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/** HTTP for units of measure. Global — no organization path segment. */
@RestController
@RequestMapping("/api/v1/uoms")
class UomController {

    private final UomService uoms;

    UomController(UomService uoms) {
        this.uoms = uoms;
    }

    @GetMapping
    CursorPage<UomView> list(@RequestParam(required = false) String cursor,
                            @RequestParam(defaultValue = "50") int limit) {
        return uoms.list(cursor, limit);
    }

    @GetMapping("/{id}")
    ResponseEntity<UomView> get(@PathVariable UUID id) {
        return withETag(uoms.getById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<UomView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateUomRequest request) {
        UomView created = uoms.create(idempotencyKey, 
                new CreateUomCommand(request.organizationId(), request.code(), request.name())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/uoms/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<UomView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateUomRequest request) {

        return withETag(uoms.update(id, ETag.require(ifMatch),
                new UpdateUomCommand(request.organizationId(), request.name())));
    }

    private static ResponseEntity<UomView> withETag(UomView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
