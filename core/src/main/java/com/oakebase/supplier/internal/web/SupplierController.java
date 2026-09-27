package com.oakebase.supplier.internal.web;

import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import com.oakebase.supplier.api.view.SupplierView;
import com.oakebase.supplier.internal.service.SupplierService;
import com.oakebase.supplier.internal.service.command.CreateSupplierCommand;
import com.oakebase.supplier.internal.service.command.UpdateSupplierCommand;
import com.oakebase.supplier.internal.web.request.CreateSupplierRequest;
import com.oakebase.supplier.internal.web.request.UpdateSupplierRequest;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/** HTTP for suppliers. Conventions as in {@code ProductController}. */
@RestController
@RequestMapping("/api/v1/suppliers")
class SupplierController {

    private final SupplierService suppliers;

    SupplierController(SupplierService suppliers) {
        this.suppliers = suppliers;
    }

    @GetMapping
    CursorPage<SupplierView> list(@RequestParam UUID organizationId,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false) String cursor,
                                  @RequestParam(defaultValue = "50") int limit) {
        return suppliers.listFor(organizationId, q, cursor, limit);
    }

    @GetMapping("/{id}")
    ResponseEntity<SupplierView> get(@PathVariable UUID id) {
        return withETag(suppliers.getById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<SupplierView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateSupplierRequest request) {
        SupplierView created = suppliers.create(idempotencyKey, new CreateSupplierCommand(
                request.organizationId(), request.code(), request.name(), request.legalName(),
                request.supplierKindOrDefault(), request.nationalId(), request.bin(),
                request.tin(), request.tradeLicenseNo(), request.category(),
                request.paymentTermsDays(), request.leadTimeDays(), request.preferredOrDefault(),
                request.preferredPaymentMethod(), request.bankName(), request.bankBranch(),
                request.bankAccountNumber(), request.bankRoutingNumber(),
                request.mobileBankingProvider(), request.mobileBankingNumber(),
                request.website(), request.notes())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/suppliers/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<SupplierView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateSupplierRequest request) {

        return withETag(suppliers.update(id, ETag.require(ifMatch), new UpdateSupplierCommand(
                request.name(), request.legalName(), request.supplierKind(),
                request.nationalId(), request.bin(), request.tin(), request.tradeLicenseNo(),
                request.category(), request.paymentTermsDays(), request.leadTimeDays(),
                request.preferredOrDefault(), request.preferredPaymentMethod(),
                request.bankName(), request.bankBranch(), request.bankAccountNumber(),
                request.bankRoutingNumber(), request.mobileBankingProvider(),
                request.mobileBankingNumber(), request.website(), request.notes())));
    }

    @PostMapping("/{id}/archive")
    ResponseEntity<SupplierView> archive(@PathVariable UUID id) {
        return withETag(suppliers.archive(id));
    }

    @PostMapping("/{id}/activate")
    ResponseEntity<SupplierView> activate(@PathVariable UUID id) {
        return withETag(suppliers.activate(id));
    }

    private static ResponseEntity<SupplierView> withETag(SupplierView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
