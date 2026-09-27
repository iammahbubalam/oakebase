package com.oakebase.catalog.internal.web;

import com.oakebase.catalog.api.view.TaxCodeView;
import com.oakebase.catalog.internal.service.TaxCodeService;
import com.oakebase.catalog.internal.service.command.CreateTaxCodeCommand;
import com.oakebase.catalog.internal.service.command.UpdateTaxCodeCommand;
import com.oakebase.catalog.internal.web.request.CreateTaxCodeRequest;
import com.oakebase.catalog.internal.web.request.UpdateTaxCodeRequest;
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

/** HTTP for tax codes. Global — no organization path segment. */
@RestController
@RequestMapping("/api/v1/tax-codes")
class TaxCodeController {

    private final TaxCodeService taxCodes;

    TaxCodeController(TaxCodeService taxCodes) {
        this.taxCodes = taxCodes;
    }

    @GetMapping
    CursorPage<TaxCodeView> list(@RequestParam(required = false) String cursor,
                            @RequestParam(defaultValue = "50") int limit) {
        return taxCodes.list(cursor, limit);
    }

    @GetMapping("/{id}")
    ResponseEntity<TaxCodeView> get(@PathVariable UUID id) {
        return withETag(taxCodes.getById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<TaxCodeView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateTaxCodeRequest request) {
        TaxCodeView created = taxCodes.create(idempotencyKey, new CreateTaxCodeCommand(
                request.organizationId(), request.code(), request.name(), request.rate(),
                request.priceInclusiveOrDefault(), request.inputAccountId(),
                request.outputAccountId())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/tax-codes/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<TaxCodeView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateTaxCodeRequest request) {

        return withETag(taxCodes.update(id, ETag.require(ifMatch), new UpdateTaxCodeCommand(
                request.organizationId(), request.name(), request.rate(),
                request.priceInclusiveOrDefault(), request.inputAccountId(),
                request.outputAccountId())));
    }

    private static ResponseEntity<TaxCodeView> withETag(TaxCodeView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
