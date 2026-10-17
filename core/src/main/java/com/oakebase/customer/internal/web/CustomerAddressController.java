package com.oakebase.customer.internal.web;

import com.oakebase.customer.api.view.CustomerAddressView;
import com.oakebase.customer.internal.service.CustomerAddressService;
import com.oakebase.customer.internal.service.command.CreateCustomerAddressCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerAddressCommand;
import com.oakebase.customer.internal.web.request.CreateCustomerAddressRequest;
import com.oakebase.customer.internal.web.request.SetAddressPointRequest;
import com.oakebase.customer.internal.web.request.UpdateCustomerAddressRequest;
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

/** HTTP for a customer's addresses. */
@RestController
@RequestMapping("/api/v1/customers/{customerId}/addresses")
class CustomerAddressController {

    private final CustomerAddressService addresses;

    CustomerAddressController(CustomerAddressService addresses) {
        this.addresses = addresses;
    }

    @GetMapping
    List<CustomerAddressView> list(@PathVariable UUID customerId) {
        return addresses.listFor(customerId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CustomerAddressView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID customerId,
            @Valid @RequestBody CreateCustomerAddressRequest request) {

        CustomerAddressView created = addresses.create(idempotencyKey, customerId, new CreateCustomerAddressCommand(
                request.addressType(), request.address(), request.isDefaultOrFalse(),
                request.point() == null ? null : request.point().toCommand())).body();

        return ResponseEntity
                .created(UriComponentsBuilder
                        .fromPath("/api/v1/customers/{customerId}/addresses/{id}")
                        .buildAndExpand(customerId, created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{addressId}")
    ResponseEntity<CustomerAddressView> update(
            @PathVariable UUID customerId, @PathVariable UUID addressId,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateCustomerAddressRequest request) {

        CustomerAddressView updated = addresses.update(customerId, addressId, ETag.require(ifMatch),
                new UpdateCustomerAddressCommand(request.addressType(), request.address(),
                        request.isDefaultOrFalse()));

        return ResponseEntity.ok().eTag(ETag.of(updated.version())).body(updated);
    }

    /** Saves where the address is on the map (core plan 31). A command of its own, so editing the address text can never erase it. */
    @PutMapping("/{addressId}/point")
    ResponseEntity<CustomerAddressView> setPoint(
            @PathVariable UUID customerId, @PathVariable UUID addressId,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody SetAddressPointRequest request) {
        CustomerAddressView updated = addresses.setPoint(customerId, addressId, ETag.require(ifMatch), request.toCommand());
        return ResponseEntity.ok().eTag(ETag.of(updated.version())).body(updated);
    }

    @DeleteMapping("/{addressId}/point")
    ResponseEntity<CustomerAddressView> clearPoint(
            @PathVariable UUID customerId, @PathVariable UUID addressId,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        CustomerAddressView updated = addresses.clearPoint(customerId, addressId, ETag.require(ifMatch));
        return ResponseEntity.ok().eTag(ETag.of(updated.version())).body(updated);
    }

    @DeleteMapping("/{addressId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> delete(@PathVariable UUID customerId, @PathVariable UUID addressId) {
        addresses.delete(customerId, addressId);
        return ResponseEntity.noContent().build();
    }
}
