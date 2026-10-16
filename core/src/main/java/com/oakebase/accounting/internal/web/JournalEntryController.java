package com.oakebase.accounting.internal.web;

import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.internal.service.ManualJournalService;
import com.oakebase.accounting.internal.web.request.CreateJournalEntryRequest;
import com.oakebase.accounting.internal.web.request.ReverseJournalEntryRequest;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.IdempotencyKey;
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
import java.util.UUID;

/**
 * HTTP for manual journal entries — an accountant's adjusting entry and the opening-balance entry.
 * Both mutating routes require {@code Idempotency-Key} (rule 13). There is no {@code PUT} and no
 * {@code DELETE}: a posted entry never changes, and a mistake is fixed by {@code /reverse}.
 */
@RestController
@RequestMapping("/api/v1/journal-entries")
class JournalEntryController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final ManualJournalService journal;

    JournalEntryController(ManualJournalService journal) {
        this.journal = journal;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<JournalEntryView> post(
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody CreateJournalEntryRequest request) {

        IdempotentResult<JournalEntryView> result = journal.post(
                IdempotencyKey.require(idempotencyKey), request.toCommand());
        return ResponseEntity
                .status(result.status())
                .location(UriComponentsBuilder.fromPath("/api/v1/journal-entries/{id}")
                        .buildAndExpand(result.body().id()).toUri())
                .body(result.body());
    }

    /** Newest first; every filter optional, {@code from}/{@code to} inclusive (core plan 18e-3). */
    @GetMapping
    CursorPage<JournalEntryView> list(@RequestParam UUID organizationId,
                                      @RequestParam(required = false) UUID locationId,
                                      @RequestParam(required = false) UUID orgUnitId,
                                      @RequestParam(required = false) String sourceDocType,
                                      @RequestParam(required = false) UUID accountId,
                                      @RequestParam(required = false) Instant from,
                                      @RequestParam(required = false) Instant to,
                                      @RequestParam(required = false) String cursor,
                                      @RequestParam(defaultValue = "50") int limit) {
        return journal.list(organizationId, locationId, orgUnitId, sourceDocType, accountId, from, to, cursor, limit);
    }

    @GetMapping("/{id}")
    JournalEntryView get(@PathVariable UUID id) {
        return journal.getById(id);
    }

    @PostMapping("/{id}/reverse")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<JournalEntryView> reverse(
            @PathVariable UUID id,
            @Parameter(required = true) @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody ReverseJournalEntryRequest request) {

        IdempotentResult<JournalEntryView> result = journal.reverse(
                IdempotencyKey.require(idempotencyKey), id, request.occurredAt());
        return ResponseEntity.status(result.status()).body(result.body());
    }
}
