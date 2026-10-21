package com.oakebase.accounting.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/**
 * Everything this module can refuse, in one file. Not published in {@code api} — other modules
 * call the published query/command interfaces; only HTTP clients see these codes.
 *
 * <p>Grows slice by slice: chart of accounts and fiscal-calendar codes are here now; journal
 * codes arrive with that slice.
 *
 * <p>No code for an invalid {@code accountType}/{@code normalBalance}/{@code role} string — that
 * is a {@code 400} Bean Validation failure at the request boundary, backed by the database
 * {@code CHECK}, the same split {@code catalog}/{@code supplier}/{@code inventory} use.
 */
public enum AccountingError implements ErrorCode {

    ACCOUNT_NOT_FOUND("ACCOUNTING.ACCOUNT_NOT_FOUND", Problem.NOT_FOUND,
            "No account exists with that id, or it is outside your scope."),
    ACCOUNT_CODE_TAKEN("ACCOUNTING.ACCOUNT_CODE_TAKEN", Problem.CONFLICT,
            "Another account in this organization already uses this code. Codes are unique per "
                    + "organization and cannot be changed once set."),
    ACCOUNT_ROLE_TAKEN("ACCOUNTING.ACCOUNT_ROLE_TAKEN", Problem.CONFLICT,
            "Another account in this organization already carries this role. A role maps to exactly "
                    + "one account."),
    ACCOUNT_PARENT_INVALID("ACCOUNTING.ACCOUNT_PARENT_INVALID", Problem.CONFLICT,
            "The parent must be another account in the same organization, and may not be this "
                    + "account or one of its descendants."),
    ACCOUNT_ORGANIZATION_INACTIVE("ACCOUNTING.ACCOUNT_ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived. Both are reported the same way so the "
                    + "response cannot be used to probe for existence."),
    ACCOUNT_IN_USE("ACCOUNTING.ACCOUNT_IN_USE", Problem.CONFLICT,
            "The account has journal lines posted against it, so it cannot be archived or given a control role "
                    + "(receivable, payable, inventory, goods received not invoiced, tax): its past postings were made "
                    + "by hand and would no longer match the sub-ledger."),

    FISCAL_YEAR_NOT_FOUND("ACCOUNTING.FISCAL_YEAR_NOT_FOUND", Problem.NOT_FOUND,
            "No fiscal year exists with that id, or it is outside your scope."),
    FISCAL_YEAR_OVERLAPS("ACCOUNTING.FISCAL_YEAR_OVERLAPS", Problem.CONFLICT,
            "A fiscal year already covers part of that date range for this organization. Years may "
                    + "not overlap."),
    FISCAL_PERIOD_NOT_FOUND("ACCOUNTING.FISCAL_PERIOD_NOT_FOUND", Problem.NOT_FOUND,
            "No fiscal period exists with that id, or it is outside your scope."),
    PERIOD_ALREADY_CLOSED("ACCOUNTING.PERIOD_ALREADY_CLOSED", Problem.CONFLICT,
            "The fiscal period is already closed."),
    PERIOD_ALREADY_OPEN("ACCOUNTING.PERIOD_ALREADY_OPEN", Problem.CONFLICT,
            "The fiscal period is already open."),
    PERIOD_HAS_UNPOSTED_DOCUMENTS("ACCOUNTING.PERIOD_HAS_UNPOSTED_DOCUMENTS", Problem.CONFLICT,
            "The fiscal period still has unposted documents in it and cannot be closed. (The check "
                    + "itself lands with purchasing/sales, which own the documents.)"),

    NO_PERIOD_FOR_DATE("ACCOUNTING.NO_PERIOD_FOR_DATE", Problem.UNPROCESSABLE,
            "No fiscal period covers that date for this organization. Create the fiscal year first."),
    PERIOD_CLOSED("ACCOUNTING.PERIOD_CLOSED", Problem.UNPROCESSABLE,
            "The fiscal period that date falls in is closed. Reopen it or post into an open period."),
    ACCOUNT_ROLE_NOT_MAPPED("ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED", Problem.CONFLICT,
            "The chart of accounts has no active, postable account for a role this posting needs (for example "
                    + "Inventory, Inventory Loss, Inventory Gain or Opening Balance Equity). Map the role to an account "
                    + "in the chart, then retry."),
    ACCOUNT_SYSTEM_ONLY("ACCOUNTING.ACCOUNT_SYSTEM_ONLY", Problem.UNPROCESSABLE,
            "An entry names a control account that its source may not post to: inventory, goods received not invoiced "
                    + "and tax accounts are never posted by a manual journal, and inventory only by documents that move "
                    + "stock. Correct the stock or the document instead; for a receivable or payable, post an adjustment "
                    + "that names the customer or supplier."),
    CONTROL_ADJUSTMENT_NEEDS_PARTY("ACCOUNTING.CONTROL_ADJUSTMENT_NEEDS_PARTY", Problem.UNPROCESSABLE,
            "A manual line on the receivables account must name a customer, and on the payables account a supplier, so "
                    + "that party's ledger stays whole. Add the customerId or supplierId."),
    ACCOUNT_NOT_POSTABLE("ACCOUNTING.ACCOUNT_NOT_POSTABLE", Problem.UNPROCESSABLE,
            "A line names an account that is a heading or archived. Only postable, active accounts "
                    + "receive journal lines."),
    ACCOUNT_ORGANIZATION_MISMATCH("ACCOUNTING.ACCOUNT_ORGANIZATION_MISMATCH", Problem.UNPROCESSABLE,
            "A line names an account that does not belong to the entry's organization."),
    LOCATION_NOT_FOUND("ACCOUNTING.LOCATION_NOT_FOUND", Problem.UNPROCESSABLE,
            "The entry names a location that does not exist, belongs to another organization, is archived, "
                    + "or is the system transit location. Post to an active location of the same "
                    + "organization, or to none."),
    ORG_UNIT_NOT_FOUND("ACCOUNTING.ORG_UNIT_NOT_FOUND", Problem.UNPROCESSABLE,
            "The entry names an org unit that does not exist, belongs to another organization or is "
                    + "archived. Leave it out to use the location's own org unit."),
    JOURNAL_NOT_BALANCED("ACCOUNTING.JOURNAL_NOT_BALANCED", Problem.UNPROCESSABLE,
            "The entry's debits and credits are not equal. Every journal entry must balance."),
    JOURNAL_TOO_FEW_LINES("ACCOUNTING.JOURNAL_TOO_FEW_LINES", Problem.UNPROCESSABLE,
            "A journal entry needs at least two lines."),
    JOURNAL_LINE_DEBIT_XOR_CREDIT("ACCOUNTING.JOURNAL_LINE_DEBIT_XOR_CREDIT", Problem.VALIDATION,
            "Each line carries a debit or a credit — not both, and not neither. Amounts are "
                    + "non-negative."),
    JOURNAL_LINE_PARTNER_AMBIGUOUS("ACCOUNTING.JOURNAL_LINE_PARTNER_AMBIGUOUS", Problem.VALIDATION,
            "A line is tagged with both a customer and a supplier. A line is AR, or AP, or "
                    + "neither."),
    ENTRY_NOT_FOUND("ACCOUNTING.ENTRY_NOT_FOUND", Problem.NOT_FOUND,
            "No journal entry exists with that id, or it is outside your scope."),
    ALREADY_REVERSED("ACCOUNTING.ALREADY_REVERSED", Problem.CONFLICT,
            "That journal entry has already been reversed. An entry can be reversed at most once."),
    CANNOT_REVERSE_A_REVERSAL("ACCOUNTING.CANNOT_REVERSE_A_REVERSAL", Problem.CONFLICT,
            "That journal entry is itself a reversal and cannot be reversed. Reverse the original "
                    + "instead."),
    PERIOD_LOCK_TIMEOUT("ACCOUNTING.PERIOD_LOCK_TIMEOUT", Problem.CONFLICT,
            "Another posting is holding this fiscal period locked. Retry shortly."),
    ENTRY_HAS_ALLOCATIONS("ACCOUNTING.ENTRY_HAS_ALLOCATIONS", Problem.CONFLICT,
            "This entry has at least one payment allocated against it — as the invoice being paid, "
                    + "or as the payment itself — and cannot be reversed. Correct it with a manual "
                    + "adjusting entry instead."),
    ALLOCATION_EXCEEDS_REMAINING_BALANCE("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE",
            Problem.CONFLICT,
            "This payment is larger than what the targeted invoice still owes."),
    ENTRY_OWNED_BY_DOCUMENT("ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT", Problem.CONFLICT,
            "This entry belongs to a delivery, goods receipt, sales invoice, supplier invoice or "
                    + "direct purchase, and cannot be reversed through this generic endpoint — doing "
                    + "so would leave stock, reservations or billed-quantity state out of sync with "
                    + "what the ledger now shows. A delivery or goods receipt has its own /reverse "
                    + "route that unwinds both; the other three currently have no correction path at "
                    + "all — a genuine mistake needs a manual adjustment recorded outside this API.");

    private final String code;
    private final Problem problem;
    private final String description;

    AccountingError(String code, Problem problem, String description) {
        this.code = code;
        this.problem = problem;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public Problem problem() {
        return problem;
    }

    @Override
    public String description() {
        return description;
    }
}
