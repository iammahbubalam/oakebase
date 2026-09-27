package com.oakebase.catalog.internal.web;

import com.oakebase.catalog.api.view.UomConversionView;
import com.oakebase.catalog.internal.service.UomConversionService;
import com.oakebase.catalog.internal.service.command.CreateUomConversionCommand;
import com.oakebase.catalog.internal.web.request.CreateUomConversionRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** HTTP for a product's unit-of-measure conversions. Create and delete only — see {@code UomConversion}. */
@RestController
@RequestMapping("/api/v1/products/{productId}/conversions")
class UomConversionController {

    private final UomConversionService conversions;

    UomConversionController(UomConversionService conversions) {
        this.conversions = conversions;
    }

    @GetMapping
    List<UomConversionView> list(@PathVariable UUID productId) {
        return conversions.listFor(productId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<UomConversionView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID productId, @Valid @RequestBody CreateUomConversionRequest request) {

        UomConversionView created = conversions.create(idempotencyKey, productId, new CreateUomConversionCommand(
                request.fromUomId(), request.toUomId(), request.factor())).body();

        return ResponseEntity
                .created(UriComponentsBuilder
                        .fromPath("/api/v1/products/{productId}/conversions/{id}")
                        .buildAndExpand(productId, created.id()).toUri())
                .body(created);
    }

    @DeleteMapping("/{conversionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> delete(@PathVariable UUID productId, @PathVariable UUID conversionId) {
        conversions.delete(productId, conversionId);
        return ResponseEntity.noContent().build();
    }
}
