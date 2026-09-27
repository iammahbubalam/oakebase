package com.oakebase.sales.internal.web;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.DeliveryService;
import com.oakebase.sales.internal.web.request.RecordDeliveryRequest;
import com.oakebase.sales.internal.web.request.ReverseDeliveryRequest;
import com.oakebase.sales.internal.web.view.DeliveryResponse;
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
 * update and no delete; a mis-keyed delivery is corrected with {@code /reverse}, which posts a new,
 * opposing delivery and never touches the original (rule 3), and is refused once any of its lines
 * has been billed on a {@code SalesInvoice} — mirrors {@code GoodsReceipt}'s own invoiced-guard
 * history. {@code SALES.SELL} is checked at the order's own warehouse inside
 * {@link DeliveryService}, never here (rule 12).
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
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<DeliveryResponse> deliver(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RecordDeliveryRequest request) {

        IdempotentResult<DeliveryResponse> result = deliveries.deliver(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/deliveries/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    /** Creates a new, opposing delivery — the response body's {@code id} is the reversal's own, not
     *  the original's, so {@code Location} points at the new row exactly as {@code /deliveries}
     *  does. Refused once any line has been billed on a sales invoice ({@code SALES.
     *  DELIVERY_ALREADY_INVOICED}) — see {@link DeliveryService#reverse}'s own javadoc. */
    @PostMapping("/{id}/reverse")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<DeliveryResponse> reverse(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody ReverseDeliveryRequest request) {

        IdempotentResult<DeliveryResponse> result = deliveries.reverse(
                IdempotencyKey.require(idempotencyKey), id, request.occurredAt());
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
