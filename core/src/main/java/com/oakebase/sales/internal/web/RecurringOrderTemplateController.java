package com.oakebase.sales.internal.web;

import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.ETag;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.sales.internal.service.RecurringOrderTemplateService;
import com.oakebase.sales.internal.web.request.CreateRecurringOrderTemplateRequest;
import com.oakebase.sales.internal.web.request.PrepareDraftsRequest;
import com.oakebase.sales.internal.web.request.UpdateRecurringOrderTemplateRequest;
import com.oakebase.sales.internal.web.view.DueDeliveryResponse;
import com.oakebase.sales.internal.web.view.PreparedDraftsResponse;
import com.oakebase.sales.internal.web.view.RecurringOrderTemplateResponse;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * HTTP for {@code RecurringOrderTemplate} — one customer's delivery schedule (plan 16), never
 * anything a scheduler reads. Editing is plain mutable master data: optimistic
 * concurrency via {@code ETag}/{@code If-Match}, same convention {@code WarehouseController}/
 * {@code CustomerController} already use for this exact shape of aggregate — no
 * {@code Idempotency-Key} here. Status transitions ({@code pause}/{@code resume}/{@code archive})
 * are their own command endpoints, not folded into the field-replacing {@code PUT} — CLAUDE.md's
 * own convention: state transitions are commands, not {@code PATCH status}.
 * {@code SALES.MANAGE_TEMPLATES} is checked at the organization inside
 * {@link RecurringOrderTemplateService}, never here (rule 12).
 *
 * <p>{@code GET /due} lists who is due on a date; {@code POST /due/drafts} prepares unpriced DRAFT
 * orders for the ones staff choose — that one creates documents, so it takes {@code Idempotency-Key}.
 */
@RestController
@RequestMapping("/api/v1/recurring-order-templates")
class RecurringOrderTemplateController {

    private final RecurringOrderTemplateService templates;

    RecurringOrderTemplateController(RecurringOrderTemplateService templates) {
        this.templates = templates;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<RecurringOrderTemplateResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateRecurringOrderTemplateRequest request) {

        RecurringOrderTemplateResponse created = templates.create(idempotencyKey, request.toCommand()).body();
        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/recurring-order-templates/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PutMapping("/{id}")
    ResponseEntity<RecurringOrderTemplateResponse> update(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateRecurringOrderTemplateRequest request) {

        return withETag(templates.update(id, ETag.require(ifMatch), request.toCommand()));
    }

    @PostMapping("/{id}/pause")
    ResponseEntity<RecurringOrderTemplateResponse> pause(@PathVariable UUID id) {
        return withETag(templates.pause(id));
    }

    @PostMapping("/{id}/resume")
    ResponseEntity<RecurringOrderTemplateResponse> resume(@PathVariable UUID id) {
        return withETag(templates.resume(id));
    }

    @PostMapping("/{id}/archive")
    ResponseEntity<RecurringOrderTemplateResponse> archive(@PathVariable UUID id) {
        return withETag(templates.archive(id));
    }

    @GetMapping("/due")
    List<DueDeliveryResponse> due(@RequestParam UUID organizationId, @RequestParam LocalDate date) {
        return templates.due(organizationId, date);
    }

    @PostMapping("/due/drafts")
    ResponseEntity<PreparedDraftsResponse> prepareDrafts(
            @Parameter(required = true) @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody PrepareDraftsRequest request) {

        IdempotentResult<PreparedDraftsResponse> result = templates.prepareDrafts(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{id}")
    ResponseEntity<RecurringOrderTemplateResponse> get(@PathVariable UUID id) {
        return withETag(templates.getById(id));
    }

    @GetMapping
    CursorPage<RecurringOrderTemplateResponse> listFor(
            @RequestParam UUID organizationId, @RequestParam UUID customerId,
            @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "50") int limit) {
        return templates.listFor(organizationId, customerId, cursor, limit);
    }

    private static ResponseEntity<RecurringOrderTemplateResponse> withETag(RecurringOrderTemplateResponse view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
