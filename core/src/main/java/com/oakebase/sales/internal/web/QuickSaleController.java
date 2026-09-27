package com.oakebase.sales.internal.web;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.QuickSaleService;
import com.oakebase.sales.internal.web.request.QuickSaleRequest;
import com.oakebase.sales.internal.web.view.QuickSaleResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * HTTP for the instant-sale orchestration (plan 14) — one call runs create → confirm → deliver →
 * invoice, and a {@code CustomerReceipt} too when {@code amountPaidNow} is given. Every document it
 * creates is the ordinary {@code SalesOrder}/{@code Delivery}/{@code SalesInvoice}/
 * {@code CustomerReceipt} a staged sale produces — see each one's own endpoint for how to read,
 * correct or settle them afterward. Authorization is checked inside {@link QuickSaleService}, never
 * here (rule 12).
 */
@RestController
@RequestMapping("/api/v1/sales-orders/quick-sale")
class QuickSaleController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final QuickSaleService quickSales;

    QuickSaleController(QuickSaleService quickSales) {
        this.quickSales = quickSales;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<QuickSaleResponse> sell(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody QuickSaleRequest request) {

        IdempotentResult<QuickSaleResponse> result = quickSales.sell(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/sales-orders/{id}")
                        .buildAndExpand(result.body().order().id()).toUri())
                .body(result.body());
    }
}
