package com.oakebase.supplier.internal.web;

import com.oakebase.platform.api.web.ETag;
import com.oakebase.supplier.api.view.SupplierContactView;
import com.oakebase.supplier.internal.service.SupplierContactService;
import com.oakebase.supplier.internal.service.command.CreateSupplierContactCommand;
import com.oakebase.supplier.internal.service.command.UpdateSupplierContactCommand;
import com.oakebase.supplier.internal.web.request.CreateSupplierContactRequest;
import com.oakebase.supplier.internal.web.request.UpdateSupplierContactRequest;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** HTTP for a supplier's contacts. */
@RestController
@RequestMapping("/api/v1/suppliers/{supplierId}/contacts")
class SupplierContactController {

    private final SupplierContactService contacts;

    SupplierContactController(SupplierContactService contacts) {
        this.contacts = contacts;
    }

    @GetMapping
    List<SupplierContactView> list(@PathVariable UUID supplierId) {
        return contacts.listFor(supplierId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<SupplierContactView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID supplierId,
            @Valid @RequestBody CreateSupplierContactRequest request) {

        SupplierContactView created = contacts.create(idempotencyKey, supplierId, new CreateSupplierContactCommand(
                request.name(), request.designation(), request.phone(), request.email(),
                request.primaryOrFalse())).body();

        return ResponseEntity
                .created(UriComponentsBuilder
                        .fromPath("/api/v1/suppliers/{supplierId}/contacts/{id}")
                        .buildAndExpand(supplierId, created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{contactId}")
    ResponseEntity<SupplierContactView> update(
            @PathVariable UUID supplierId, @PathVariable UUID contactId,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateSupplierContactRequest request) {

        SupplierContactView updated = contacts.update(supplierId, contactId, ETag.require(ifMatch),
                new UpdateSupplierContactCommand(request.name(), request.designation(),
                        request.phone(), request.email(), request.primaryOrFalse()));

        return ResponseEntity.ok().eTag(ETag.of(updated.version())).body(updated);
    }

    @DeleteMapping("/{contactId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> delete(@PathVariable UUID supplierId, @PathVariable UUID contactId) {
        contacts.delete(supplierId, contactId);
        return ResponseEntity.noContent().build();
    }
}
