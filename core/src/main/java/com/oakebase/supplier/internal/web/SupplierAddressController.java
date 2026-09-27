package com.oakebase.supplier.internal.web;

import com.oakebase.platform.api.web.ETag;
import com.oakebase.supplier.api.view.SupplierAddressView;
import com.oakebase.supplier.internal.service.SupplierAddressService;
import com.oakebase.supplier.internal.service.command.CreateSupplierAddressCommand;
import com.oakebase.supplier.internal.service.command.UpdateSupplierAddressCommand;
import com.oakebase.supplier.internal.web.request.CreateSupplierAddressRequest;
import com.oakebase.supplier.internal.web.request.UpdateSupplierAddressRequest;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** HTTP for a supplier's addresses. */
@RestController
@RequestMapping("/api/v1/suppliers/{supplierId}/addresses")
class SupplierAddressController {

    private final SupplierAddressService addresses;

    SupplierAddressController(SupplierAddressService addresses) {
        this.addresses = addresses;
    }

    @GetMapping
    List<SupplierAddressView> list(@PathVariable UUID supplierId) {
        return addresses.listFor(supplierId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<SupplierAddressView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID supplierId,
            @Valid @RequestBody CreateSupplierAddressRequest request) {

        SupplierAddressView created = addresses.create(idempotencyKey, supplierId, new CreateSupplierAddressCommand(
                request.addressType(), request.address(), request.isDefaultOrFalse())).body();

        return ResponseEntity
                .created(UriComponentsBuilder
                        .fromPath("/api/v1/suppliers/{supplierId}/addresses/{id}")
                        .buildAndExpand(supplierId, created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{addressId}")
    ResponseEntity<SupplierAddressView> update(
            @PathVariable UUID supplierId, @PathVariable UUID addressId,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateSupplierAddressRequest request) {

        SupplierAddressView updated = addresses.update(supplierId, addressId, ETag.require(ifMatch),
                new UpdateSupplierAddressCommand(request.addressType(), request.address(),
                        request.isDefaultOrFalse()));

        return ResponseEntity.ok().eTag(ETag.of(updated.version())).body(updated);
    }

    @DeleteMapping("/{addressId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> delete(@PathVariable UUID supplierId, @PathVariable UUID addressId) {
        addresses.delete(supplierId, addressId);
        return ResponseEntity.noContent().build();
    }
}
