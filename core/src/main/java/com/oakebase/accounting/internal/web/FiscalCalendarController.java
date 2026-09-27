package com.oakebase.accounting.internal.web;

import com.oakebase.accounting.api.view.FiscalPeriodView;
import com.oakebase.accounting.api.view.FiscalYearView;
import com.oakebase.accounting.internal.service.FiscalCalendarService;
import com.oakebase.accounting.internal.service.command.CreateFiscalYearCommand;
import com.oakebase.accounting.internal.web.request.CreateFiscalYearRequest;
import com.oakebase.platform.api.web.ETag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

/**
 * HTTP for the fiscal calendar. A year is created with its twelve periods; periods are closed and
 * reopened one at a time. Conventions as in {@code AccountController}.
 */
@RestController
class FiscalCalendarController {

    private final FiscalCalendarService calendar;

    FiscalCalendarController(FiscalCalendarService calendar) {
        this.calendar = calendar;
    }

    @GetMapping("/api/v1/fiscal-years")
    List<FiscalYearView> listYears(@RequestParam UUID organizationId) {
        return calendar.listYears(organizationId);
    }

    @GetMapping("/api/v1/fiscal-years/{id}")
    ResponseEntity<FiscalYearView> getYear(@PathVariable UUID id) {
        FiscalYearView view = calendar.getYear(id);
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }

    @PostMapping("/api/v1/fiscal-years")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<FiscalYearView> createYear(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateFiscalYearRequest request) {
        FiscalYearView created = calendar.createYear(idempotencyKey, 
                new CreateFiscalYearCommand(request.organizationId(), request.startsOn())).body();
        return ResponseEntity
                .created(UriComponentsBuilder.fromPath("/api/v1/fiscal-years/{id}")
                        .buildAndExpand(created.id()).toUri())
                .eTag(ETag.of(created.version()))
                .body(created);
    }

    @PostMapping("/api/v1/fiscal-periods/{id}/close")
    ResponseEntity<FiscalPeriodView> closePeriod(@PathVariable UUID id) {
        return withETag(calendar.closePeriod(id));
    }

    @PostMapping("/api/v1/fiscal-periods/{id}/reopen")
    ResponseEntity<FiscalPeriodView> reopenPeriod(@PathVariable UUID id) {
        return withETag(calendar.reopenPeriod(id));
    }

    private static ResponseEntity<FiscalPeriodView> withETag(FiscalPeriodView view) {
        return ResponseEntity.ok().eTag(ETag.of(view.version())).body(view);
    }
}
