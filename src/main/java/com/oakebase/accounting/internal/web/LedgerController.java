package com.oakebase.accounting.internal.web;

import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.TrialBalanceRow;
import com.oakebase.accounting.internal.service.LedgerReadService;
import com.oakebase.accounting.internal.web.response.AccountBalanceResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only reporting over the general ledger. Conventions as in {@code AccountController}. */
@RestController
@RequestMapping("/api/v1/ledger")
class LedgerController {

    private final LedgerReadService ledger;

    LedgerController(LedgerReadService ledger) {
        this.ledger = ledger;
    }

    @GetMapping("/trial-balance")
    List<TrialBalanceRow> trialBalance(
            @RequestParam UUID organizationId,
            @RequestParam UUID fiscalYearId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant asOf) {
        return ledger.trialBalance(organizationId, fiscalYearId, asOf);
    }

    @GetMapping("/accounts/{accountId}/balance")
    AccountBalanceResponse accountBalance(
            @PathVariable UUID accountId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant asOf) {
        return ledger.accountBalance(accountId, asOf);
    }

    @GetMapping("/entries")
    List<JournalEntryView> entriesForDocument(
            @RequestParam UUID organizationId,
            @RequestParam String sourceDocType,
            @RequestParam UUID sourceDocId) {
        return ledger.entriesForDocument(organizationId, sourceDocType, sourceDocId);
    }
}
