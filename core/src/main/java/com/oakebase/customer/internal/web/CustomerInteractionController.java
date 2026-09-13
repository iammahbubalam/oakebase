package com.oakebase.customer.internal.web;

import com.oakebase.platform.api.web.ETag;
import com.oakebase.customer.api.view.CustomerInteractionView;
import com.oakebase.customer.internal.service.CustomerInteractionService;
import com.oakebase.customer.internal.service.command.CreateCustomerInteractionCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerInteractionCommand;
import com.oakebase.customer.internal.web.request.CreateCustomerInteractionRequest;
import com.oakebase.customer.internal.web.request.UpdateCustomerInteractionRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** HTTP for a customer's interaction log — the relationship's history. */
@RestController
@RequestMapping("/api/v1/customers/{customerId}/interactions")
class CustomerInteractionController {

    private final CustomerInteractionService interactions;

    CustomerInteractionController(CustomerInteractionService interactions) {
        this.interactions = interactions;
    }

    @GetMapping
    List<CustomerInteractionView> list(@PathVariable UUID customerId) {
        return interactions.listFor(customerId);
    }

    @PostMapping
    ResponseEntity<CustomerInteractionView> create(
            @PathVariable UUID customerId,
            @Valid @RequestBody CreateCustomerInteractionRequest request) {

        CustomerInteractionView created = interactions.create(customerId,
                new CreateCustomerInteractionCommand(request.interactionType(),
                        request.occurredAt(), request.notes()));

        return ResponseEntity
                .created(UriComponentsBuilder
                        .fromPath("/api/v1/customers/{customerId}/interactions/{id}")
                        .buildAndExpand(customerId, created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{interactionId}")
    ResponseEntity<CustomerInteractionView> update(
            @PathVariable UUID customerId, @PathVariable UUID interactionId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateCustomerInteractionRequest request) {

        CustomerInteractionView updated = interactions.update(customerId, interactionId,
                ETag.require(ifMatch), new UpdateCustomerInteractionCommand(
                        request.interactionType(), request.occurredAt(), request.notes()));

        return ResponseEntity.ok().eTag(ETag.of(updated.version())).body(updated);
    }

    @DeleteMapping("/{interactionId}")
    ResponseEntity<Void> delete(@PathVariable UUID customerId, @PathVariable UUID interactionId) {
        interactions.delete(customerId, interactionId);
        return ResponseEntity.noContent().build();
    }
}
