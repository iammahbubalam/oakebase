package com.oakebase.customer.internal.web;

import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.view.CustomerView;
import com.oakebase.customer.internal.service.CustomerService;
import com.oakebase.customer.internal.service.command.CreateCustomerCommand;
import com.oakebase.customer.internal.service.command.UpdateCustomerCommand;
import com.oakebase.customer.internal.web.request.CreateCustomerRequest;
import com.oakebase.customer.internal.web.request.UpdateCustomerRequest;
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

/**
 * HTTP for customers. Conventions as in {@code SupplierController}, plus the four stage commands —
 * state transitions are commands, never a {@code PATCH} of the {@code stage} field.
 */
@RestController
@RequestMapping("/api/v1/customers")
class CustomerController {

    private final CustomerService customers;

    CustomerController(CustomerService customers) {
        this.customers = customers;
    }

    @GetMapping
    CursorPage<CustomerView> list(@RequestParam UUID organizationId,
                                  @RequestParam(required = false) CustomerStage stage,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false) String cursor,
                                  @RequestParam(defaultValue = "50") int limit) {
        return customers.listFor(organizationId, stage, q, cursor, limit);
    }

    /** The counter's phone lookup (plan 16): 200 with the customer, or 404 {@code CUSTOMER.NOT_FOUND}. */
    @GetMapping("/lookup")
    ResponseEntity<CustomerView> lookup(@RequestParam UUID organizationId, @RequestParam String phone) {
        return withETag(customers.lookupByPhone(organizationId, phone));
    }

    @GetMapping("/{id}")
    ResponseEntity<CustomerView> get(@PathVariable UUID id) {
        return withETag(customers.getById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CustomerView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateCustomerRequest request) {
        CustomerView created = customers.create(idempotencyKey, new CreateCustomerCommand(
                request.organizationId(), request.code(), request.name(), request.legalName(),
                request.bin(), request.stageOrDefault(), request.sourceOrDefault(),
                request.externalReference(), request.category(), request.phone(),
                request.priceCategory(), request.assignedTo(),
                request.creditLimit(), request.paymentTermsDays(), request.notes())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/customers/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<CustomerView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateCustomerRequest request) {

        return withETag(customers.update(id, ETag.require(ifMatch), new UpdateCustomerCommand(
                request.name(), request.legalName(), request.bin(), request.source(),
                request.externalReference(), request.category(), request.phone(),
                request.priceCategory(), request.assignedTo(),
                request.creditLimit(), request.paymentTermsDays(), request.notes())));
    }

    @PostMapping("/{id}/archive")
    ResponseEntity<CustomerView> archive(@PathVariable UUID id) {
        return withETag(customers.archive(id));
    }

    @PostMapping("/{id}/activate")
    ResponseEntity<CustomerView> activate(@PathVariable UUID id) {
        return withETag(customers.activate(id));
    }

    @PostMapping("/{id}/qualify")
    ResponseEntity<CustomerView> qualify(@PathVariable UUID id) {
        return withETag(customers.qualify(id));
    }

    @PostMapping("/{id}/convert")
    ResponseEntity<CustomerView> convert(@PathVariable UUID id) {
        return withETag(customers.convert(id));
    }

    @PostMapping("/{id}/deactivate")
    ResponseEntity<CustomerView> deactivate(@PathVariable UUID id) {
        return withETag(customers.deactivate(id));
    }

    @PostMapping("/{id}/reactivate")
    ResponseEntity<CustomerView> reactivate(@PathVariable UUID id) {
        return withETag(customers.reactivate(id));
    }

    private static ResponseEntity<CustomerView> withETag(CustomerView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
