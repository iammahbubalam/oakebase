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
                    + "by hand and would no longer match the sub-ledger. An account that an active posting rule sends "
                    + "postings to cannot be archived or made a heading until the rule is repointed or archived."),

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
    POSTING_RULE_NOT_FOUND("ACCOUNTING.POSTING_RULE_NOT_FOUND", Problem.NOT_FOUND,
            "No posting rule with that id exists, or you may not see it."),
    POSTING_RULE_DUPLICATE("ACCOUNTING.POSTING_RULE_DUPLICATE", Problem.CONFLICT,
            "An active posting rule for this role already sets exactly these conditions, so nothing could say which applies. "
                    + "Change that rule's account or archive it."),
    POSTING_RULE_ACCOUNT_UNSUITABLE("ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE", Problem.UNPROCESSABLE,
            "The account cannot take this rule: it must belong to the organization, be active and postable, be of the type "
                    + "the role needs (sales revenue to an income account, cash to an asset account, and so on) and not "
                    + "be a system-only control account."),
    POSTING_RULE_ROLE_NOT_RULEABLE("ACCOUNTING.POSTING_RULE_ROLE_NOT_RULEABLE", Problem.UNPROCESSABLE,
            "Receivable, payable, inventory, goods-received-not-invoiced and tax roles keep their one account and take no "
                    + "posting rules: their balance is the sum of a sub-ledger."),
    POSTING_RULE_NEEDS_CONDITION("ACCOUNTING.POSTING_RULE_NEEDS_CONDITION", Problem.UNPROCESSABLE,
            "A posting rule must name at least one condition (location, org unit, product category, payment method or "
                    + "reason). A rule with none would be the default, which is the account mapped to the role."),
    POSTING_RULE_CONDITION_NOT_APPLICABLE("ACCOUNTING.POSTING_RULE_CONDITION_NOT_APPLICABLE", Problem.UNPROCESSABLE,
            "The rule names a condition that postings for this role never ask about, so it would never apply. Revenue and "
                    + "cost of goods are chosen by place, org unit and product category; cash and bank by place, org unit and "
                    + "payment method; stock losses, gains and opening equity by place, org unit, product category and reason."),
    POSTING_RULE_ACCOUNT_UNUSABLE("ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE", Problem.CONFLICT,
            "The posting rule that applies points at an account that has since been archived, made a heading or made "
                    + "system-only. A rule is never skipped silently; repoint or archive the rule, then retry."),
    ALLOCATION_PARTY_MISMATCH("ACCOUNTING.ALLOCATION_PARTY_MISMATCH", Problem.UNPROCESSABLE,
            "The two items being matched belong to different parties or organizations, or one of them names no party. Money of "
                    + "one customer or supplier never closes the bill of another."),
    ALLOCATION_ACCOUNT_MISMATCH("ACCOUNTING.ALLOCATION_ACCOUNT_MISMATCH", Problem.UNPROCESSABLE,
            "The two items being matched are not on the same receivable or payable control account, or one of them is not "
                    + "on a control account at all."),
    ALLOCATION_EXCEEDS_OPEN("ACCOUNTING.ALLOCATION_EXCEEDS_OPEN", Problem.CONFLICT,
            "The amount is more than one of the two items still has open - what it carries minus what is already matched. "
                    + "Nothing was matched."),
    ALLOCATION_NOT_FOUND("ACCOUNTING.ALLOCATION_NOT_FOUND", Problem.NOT_FOUND,
            "No match exists with that id, or it belongs to another organization, or it is itself an undo. Nothing was changed."),
    ALLOCATION_ALREADY_UNAPPLIED("ACCOUNTING.ALLOCATION_ALREADY_UNAPPLIED", Problem.CONFLICT,
            "That match has already been undone. A match is undone at most once; to match the same money again, make a new "
                    + "match."),
    ALLOCATION_DOCUMENT_NOT_FOUND("ACCOUNTING.ALLOCATION_DOCUMENT_NOT_FOUND", Problem.NOT_FOUND,
            "A document named in the settlement has no entries in this organization's books - it does not exist, belongs to "
                    + "another organization, or was never posted. Nothing was matched."),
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
    JOURNAL_LINE_DUE_NEEDS_PARTY("ACCOUNTING.JOURNAL_LINE_DUE_NEEDS_PARTY", Problem.UNPROCESSABLE,
            "A due date belongs to a receivable or payable line, the one that names a customer or a supplier. Leave it off any "
                    + "other line."),
    PAYMENT_TERM_NOT_FOUND("ACCOUNTING.PAYMENT_TERM_NOT_FOUND", Problem.NOT_FOUND,
            "No payment term exists with that id, or it is outside your scope."),
    PAYMENT_TERM_ARCHIVED("ACCOUNTING.PAYMENT_TERM_ARCHIVED", Problem.CONFLICT,
            "That payment term is archived and cannot be used on a new document. Use an active term, or none."),
    PAYMENT_TERM_INVALID("ACCOUNTING.PAYMENT_TERM_INVALID", Problem.UNPROCESSABLE,
            "A payment term has between 1 and 12 instalments; each is a percent above zero and at most 100 and a number of days "
                    + "from 0 to 3650; the days strictly increase and the percents add up to exactly 100."),
    PAYMENT_TERM_CODE_TAKEN("ACCOUNTING.PAYMENT_TERM_CODE_TAKEN", Problem.CONFLICT,
            "Another payment term of this organization already has that code."),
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
