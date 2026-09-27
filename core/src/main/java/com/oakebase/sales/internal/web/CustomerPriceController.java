package com.oakebase.sales.internal.web;

import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.CustomerPriceService;
import com.oakebase.sales.internal.web.request.SetCustomerPriceRequest;
import com.oakebase.sales.internal.web.view.CustomerPriceResponse;
import com.oakebase.sales.internal.web.view.PriceSuggestionResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * HTTP for a customer's own selling prices (plan 16). Setting a price appends a new row from a
 * moment on — nothing is ever edited — so {@code POST} is the only write. {@code SALES.MANAGE_PRICES}
 * and {@code SALES.READ} are checked in {@link CustomerPriceService}, never here (rule 12).
 */
@RestController
@RequestMapping("/api/v1")
class CustomerPriceController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final CustomerPriceService prices;

    CustomerPriceController(CustomerPriceService prices) {
        this.prices = prices;
    }

    @PostMapping("/customer-prices")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CustomerPriceResponse> set(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody SetCustomerPriceRequest request) {
        IdempotentResult<CustomerPriceResponse> result =
                prices.set(IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/customer-prices")
    List<CustomerPriceResponse> history(@RequestParam UUID organizationId, @RequestParam UUID customerId) {
        return prices.history(organizationId, customerId);
    }

    /** The value a new order line for this customer, product and unit would be pre-filled with. */
    @GetMapping("/sales-prices/suggest")
    PriceSuggestionResponse suggest(@RequestParam UUID organizationId, @RequestParam UUID customerId,
                                    @RequestParam UUID productId, @RequestParam UUID uomId) {
        return prices.suggest(organizationId, customerId, productId, uomId);
    }
}
