package com.oakebase.supplier.internal.web;

import com.oakebase.platform.api.web.ETag;
import com.oakebase.supplier.api.view.SupplierView;
import com.oakebase.supplier.internal.service.SupplierService;
import com.oakebase.supplier.internal.service.command.CreateSupplierCommand;
import com.oakebase.supplier.internal.service.command.UpdateSupplierCommand;
import com.oakebase.supplier.internal.web.request.CreateSupplierRequest;
import com.oakebase.supplier.internal.web.request.UpdateSupplierRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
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
    List<SupplierView> list(@RequestParam UUID organizationId) {
        return suppliers.listFor(organizationId);
    }

    @GetMapping("/{id}")
    ResponseEntity<SupplierView> get(@PathVariable UUID id) {
        return withETag(suppliers.getById(id));
    }

    @PostMapping
    ResponseEntity<SupplierView> create(@Valid @RequestBody CreateSupplierRequest request) {
        SupplierView created = suppliers.create(new CreateSupplierCommand(
                request.organizationId(), request.code(), request.name(), request.legalName(),
                request.supplierKindOrDefault(), request.nationalId(), request.bin(),
                request.tin(), request.tradeLicenseNo(), request.category(),
                request.paymentTermsDays(), request.leadTimeDays(), request.preferredOrDefault(),
                request.preferredPaymentMethod(), request.bankName(), request.bankBranch(),
                request.bankAccountNumber(), request.bankRoutingNumber(),
                request.mobileBankingProvider(), request.mobileBankingNumber(),
                request.website(), request.notes()));

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/suppliers/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<SupplierView> update(
            @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateSupplierRequest request) {

        return withETag(suppliers.update(id, ETag.require(ifMatch), new UpdateSupplierCommand(
                request.name(), request.legalName(), request.supplierKindOrDefault(),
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
