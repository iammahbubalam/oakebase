package com.oakebase.purchasing.internal.web;

import com.oakebase.purchasing.api.type.PaymentStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.purchasing.internal.service.DirectPurchaseService;
import com.oakebase.purchasing.internal.web.request.RecordDirectPurchaseRequest;
import com.oakebase.purchasing.internal.web.response.DirectPurchaseResponse;
import io.swagger.v3.oas.annotations.Parameter;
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

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * HTTP for {@code DirectPurchase} — the informal/cash flow: goods received and fully settled in the
 * same act, no purchase order (the aggregate's own "Why"). Append-only, no update, no delete, no
 * reverse — a mistake here is corrected with a manual inventory adjustment plus a manual journal
 * entry, exactly as any other append-only document that has no downstream reference to unwind.
 * {@code PURCHASING.DIRECT_PURCHASE} is checked at the receiving location inside
 * {@link DirectPurchaseService}, never here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/direct-purchases")
class DirectPurchaseController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final DirectPurchaseService purchases;

    DirectPurchaseController(DirectPurchaseService purchases) {
        this.purchases = purchases;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<DirectPurchaseResponse> record(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RecordDirectPurchaseRequest request) {

        IdempotentResult<DirectPurchaseResponse> result = purchases.record(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/direct-purchases/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    /** Direct purchases with live payment status. Newest first; every filter optional, {@code from}/{@code to} inclusive (core plan 18e). */
    @GetMapping
    CursorPage<DirectPurchaseResponse> list(
            @RequestParam UUID organizationId,
            @RequestParam(required = false) UUID locationId,
            @RequestParam(required = false) UUID orgUnitId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Set<PaymentStatus> paymentStatus,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return purchases.list(organizationId, locationId, orgUnitId, supplierId, from, to, paymentStatus, q, cursor, limit);
    }

    @GetMapping("/{id}")
    DirectPurchaseResponse get(@PathVariable UUID id) {
        return purchases.getById(id);
    }
}
