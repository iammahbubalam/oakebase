package com.oakebase.sales.internal.web;

import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.DeliveryService;
import com.oakebase.sales.internal.web.request.RecordDeliveryRequest;
import com.oakebase.sales.internal.web.response.DeliveryResponse;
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
 * HTTP for {@code Delivery} — a physical delivering event against a confirmed
 * {@link com.oakebase.sales.internal.domain.SalesOrder}. Append-only: there is no
 * update and no delete; {@code /reverse} arrives with the {@code SalesInvoice} slice (its
 * {@code DELIVERY_ALREADY_INVOICED} guard needs invoice lines to exist to check against — mirrors
 * {@code GoodsReceipt}'s own invoiced-guard history). {@code SALES.SELL} is checked at the order's
 * own warehouse inside {@link DeliveryService}, never here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/deliveries")
class DeliveryController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final DeliveryService deliveries;

    DeliveryController(DeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @PostMapping
    ResponseEntity<DeliveryResponse> deliver(
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RecordDeliveryRequest request) {

        IdempotentResult<DeliveryResponse> result = deliveries.deliver(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/deliveries/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    @GetMapping("/{id}")
    DeliveryResponse get(@PathVariable UUID id) {
        return deliveries.getById(id);
    }
}
