package com.oakebase.catalog.internal.web;

import com.oakebase.catalog.api.view.CategoryView;
import com.oakebase.catalog.internal.service.CategoryService;
import com.oakebase.catalog.internal.service.command.CreateCategoryCommand;
import com.oakebase.catalog.internal.service.command.UpdateCategoryCommand;
import com.oakebase.catalog.internal.web.request.CreateCategoryRequest;
import com.oakebase.catalog.internal.web.request.UpdateCategoryRequest;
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

/** HTTP for categories. Conventions as in {@code WarehouseController}. */
@RestController
@RequestMapping("/api/v1/categories")
class CategoryController {

    private final CategoryService categories;

    CategoryController(CategoryService categories) {
        this.categories = categories;
    }

    @GetMapping
    CursorPage<CategoryView> list(@RequestParam UUID organizationId,
                                @RequestParam(required = false) String cursor,
                                @RequestParam(defaultValue = "50") int limit) {
        return categories.listFor(organizationId, cursor, limit);
    }

    @GetMapping("/{id}")
    ResponseEntity<CategoryView> get(@PathVariable UUID id) {
        return withETag(categories.getById(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CategoryView> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateCategoryRequest request) {
        CategoryView created = categories.create(idempotencyKey, new CreateCategoryCommand(
                request.organizationId(), request.code(), request.name(), request.description())).body();

        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/categories/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<CategoryView> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateCategoryRequest request) {

        return withETag(categories.update(id, ETag.require(ifMatch),
                new UpdateCategoryCommand(request.name(), request.description())));
    }

    @PostMapping("/{id}/archive")
    ResponseEntity<CategoryView> archive(@PathVariable UUID id) {
        return withETag(categories.archive(id));
    }

    @PostMapping("/{id}/activate")
    ResponseEntity<CategoryView> activate(@PathVariable UUID id) {
        return withETag(categories.activate(id));
    }

    private static ResponseEntity<CategoryView> withETag(CategoryView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
