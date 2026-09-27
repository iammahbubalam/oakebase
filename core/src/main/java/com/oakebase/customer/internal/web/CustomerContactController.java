package com.oakebase.customer.internal.web;

import com.oakebase.customer.api.view.CustomerContactView;
import com.oakebase.customer.internal.service.CustomerContactService;
import com.oakebase.customer.internal.service.command.CreateCustomerContactCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerContactCommand;
import com.oakebase.customer.internal.web.request.CreateCustomerContactRequest;
import com.oakebase.customer.internal.web.request.UpdateCustomerContactRequest;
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

/** HTTP for a customer's contacts. */
@RestController
@RequestMapping("/api/v1/customers/{customerId}/contacts")
class CustomerContactController {

    private final CustomerContactService contacts;

    CustomerContactController(CustomerContactService contacts) {
        this.contacts = contacts;
    }

    @GetMapping
    List<CustomerContactView> list(@PathVariable UUID customerId) {
        return contacts.listFor(customerId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CustomerContactView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable UUID customerId,
            @Valid @RequestBody CreateCustomerContactRequest request) {

        CustomerContactView created = contacts.create(idempotencyKey, customerId, new CreateCustomerContactCommand(
                request.name(), request.designation(), request.phone(), request.email(),
                request.primaryOrFalse())).body();

        return ResponseEntity
                .created(UriComponentsBuilder
                        .fromPath("/api/v1/customers/{customerId}/contacts/{id}")
                        .buildAndExpand(customerId, created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{contactId}")
    ResponseEntity<CustomerContactView> update(
            @PathVariable UUID customerId, @PathVariable UUID contactId,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateCustomerContactRequest request) {

        CustomerContactView updated = contacts.update(customerId, contactId, ETag.require(ifMatch),
                new UpdateCustomerContactCommand(request.name(), request.designation(),
                        request.phone(), request.email(), request.primaryOrFalse()));

        return ResponseEntity.ok().eTag(ETag.of(updated.version())).body(updated);
    }

    @DeleteMapping("/{contactId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    ResponseEntity<Void> delete(@PathVariable UUID customerId, @PathVariable UUID contactId) {
        contacts.delete(customerId, contactId);
        return ResponseEntity.noContent().build();
    }
}
