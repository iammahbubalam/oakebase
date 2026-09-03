package com.oakebase.catalog.internal.web;

import com.oakebase.catalog.api.view.PriceView;
import com.oakebase.catalog.internal.service.PriceListService;
import com.oakebase.catalog.internal.service.command.SetPriceCommand;
import com.oakebase.catalog.internal.web.request.SetPriceRequest;
import com.oakebase.platform.api.web.ETag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** HTTP for a product's price. Upsert — see {@code PriceListService.set}. */
@RestController
@RequestMapping("/api/v1/products/{productId}/price")
class PriceController {

    private final PriceListService prices;

    PriceController(PriceListService prices) {
        this.prices = prices;
    }

    @GetMapping
    ResponseEntity<PriceView> get(@PathVariable UUID productId, @RequestParam UUID organizationId) {
        PriceView view = prices.get(productId, organizationId);
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }

    @PutMapping
    ResponseEntity<PriceView> set(
            @PathVariable UUID productId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody SetPriceRequest request) {

        PriceView view = prices.set(productId, ETag.optional(ifMatch),
                new SetPriceCommand(request.organizationId(), request.price()));
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
