package com.oakebase.accounting.internal.web;

import com.oakebase.accounting.api.view.PaymentTermView;
import com.oakebase.accounting.internal.service.PaymentTermService;
import com.oakebase.accounting.internal.web.request.CreatePaymentTermRequest;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import com.oakebase.shared.LifecycleStatus;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * HTTP for payment terms (core plan 43, X3e) - how an invoice or a bill falls due. Create (an {@code Idempotency-Key} is
 * accepted), read, list, archive; a term is never edited. {@code ACCOUNTING.READ} / {@code ACCOUNTING.MANAGE_ACCOUNTS} are
 * checked in the service (rule 12).
 */
@RestController
@RequestMapping("/api/v1/payment-terms")
class PaymentTermController {

    private final PaymentTermService service;

    PaymentTermController(PaymentTermService service) {
        this.service = service;
    }

    @GetMapping
    CursorPage<PaymentTermView> list(@RequestParam UUID organizationId,
                                     @RequestParam(required = false) LifecycleStatus status,
                                     @RequestParam(required = false) String cursor,
                                     @RequestParam(defaultValue = "50") int limit) {
        return service.listFor(organizationId, status, cursor, limit);
    }

    @GetMapping("/{id}")
    ResponseEntity<PaymentTermView> get(@PathVariable UUID id) {
        return withETag(service.getById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<PaymentTermView> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreatePaymentTermRequest request) {
        PaymentTermView created = service.create(idempotencyKey, request.toCommand()).body();
        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/payment-terms/{id}").buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PostMapping("/{id}/archive")
    ResponseEntity<PaymentTermView> archive(@PathVariable UUID id) {
        return withETag(service.archive(id));
    }

    private static ResponseEntity<PaymentTermView> withETag(PaymentTermView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
