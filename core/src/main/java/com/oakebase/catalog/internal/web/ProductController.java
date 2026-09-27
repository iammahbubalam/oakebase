package com.oakebase.catalog.internal.web;

import com.oakebase.catalog.api.view.ProductView;
import com.oakebase.catalog.internal.service.ProductService;
import com.oakebase.catalog.internal.service.command.CreateProductCommand;
import com.oakebase.catalog.internal.service.command.UpdateProductCommand;
import com.oakebase.catalog.internal.web.request.CreateProductRequest;
import com.oakebase.catalog.internal.web.request.UpdateProductRequest;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/** HTTP for products. Conventions as in {@code CategoryController}. */
@RestController
@RequestMapping("/api/v1/products")
class ProductController {

    private final ProductService products;

    ProductController(ProductService products) {
        this.products = products;
    }

    @GetMapping
    CursorPage<ProductView> list(@RequestParam UUID organizationId,
                                 @RequestParam(required = false) String q,
                                @RequestParam(required = false) String cursor,
                                @RequestParam(defaultValue = "50") int limit) {
        return products.listFor(organizationId, q, cursor, limit);
    }

    @GetMapping("/{id}")
    ResponseEntity<ProductView> get(@PathVariable UUID id) {
        return withETag(products.getById(id));
    }

    @GetMapping("/{id}/variants")
    List<ProductView> variants(@PathVariable UUID id) {
        return products.variantsOf(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<ProductView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateProductRequest request) {
        ProductView created = products.create(idempotencyKey, new CreateProductCommand(
                request.organizationId(), request.code(), request.name(), request.description(),
                request.categoryId(), request.baseUomId(), request.taxCodeId(),
                request.parentProductId(), request.brand(), request.barcode(),
                request.manufacturer(), request.netWeight(), request.packSize(),
                request.countryOfOrigin(), request.reorderPoint(), request.attributes(),
                request.batchTrackedOrDefault(), request.shelfLifeDays())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/products/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<ProductView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateProductRequest request) {

        return withETag(products.update(id, ETag.require(ifMatch), new UpdateProductCommand(
                request.name(), request.description(), request.categoryId(), request.baseUomId(),
                request.taxCodeId(), request.parentProductId(), request.brand(),
                request.barcode(), request.manufacturer(), request.netWeight(),
                request.packSize(), request.countryOfOrigin(), request.reorderPoint(),
                request.attributes(), request.batchTrackedOrDefault(), request.shelfLifeDays())));
    }

    @PostMapping("/{id}/archive")
    ResponseEntity<ProductView> archive(@PathVariable UUID id) {
        return withETag(products.archive(id));
    }

    @PostMapping("/{id}/activate")
    ResponseEntity<ProductView> activate(@PathVariable UUID id) {
        return withETag(products.activate(id));
    }

    private static ResponseEntity<ProductView> withETag(ProductView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
