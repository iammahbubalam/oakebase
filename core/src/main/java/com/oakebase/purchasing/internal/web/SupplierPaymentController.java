package com.oakebase.purchasing.internal.web;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.purchasing.internal.service.SupplierPaymentService;
import com.oakebase.purchasing.internal.web.request.RecordSupplierPaymentRequest;
import com.oakebase.purchasing.internal.web.response.SupplierPaymentResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * HTTP for {@code SupplierPayment} — a payment to a supplier, unallocated against any specific
 * invoice (the aggregate's own "Why"). Append-only, no update, no delete, no reverse — a wrongly
 * recorded payment is corrected with a manual adjusting journal entry, since there is no downstream
 * document referencing this one to keep consistent. {@code PURCHASING.PAY} is checked at the
 * organization inside {@link SupplierPaymentService}, never here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/supplier-payments")
class SupplierPaymentController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final SupplierPaymentService payments;

    SupplierPaymentController(SupplierPaymentService payments) {
        this.payments = payments;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<SupplierPaymentResponse> record(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RecordSupplierPaymentRequest request) {

        IdempotentResult<SupplierPaymentResponse> result = payments.record(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/supplier-payments/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    @GetMapping("/{id}")
    SupplierPaymentResponse get(@PathVariable UUID id) {
        return payments.getById(id);
    }
}
