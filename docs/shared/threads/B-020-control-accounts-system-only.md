# B-020 — control accounts are system-only: `AccountView.postingRestriction`, `JournalEntryView.entryKind`, `ACCOUNTING.CONTROL_ADJUST`, two new refusals (core plan 43, slice X0)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
| Opened | 2026-10-21 |
| Blocks | nothing; the manual journal screen keeps working but offers accounts the server now refuses — please filter them |

A manual journal entry may no longer post to a **control account**: one whose balance is the sum of a sub-ledger (receivables and payables by customer / supplier, stock by item, tax by invoice). A hand-written line on one of them broke the customer's ledger or made stock value disagree with the books; only the flow that owns the account posts there.

## What changed in the API (all additive)

- **`AccountView.postingRestriction`** — `"ANY"` or `"SYSTEM_ONLY"`. `SYSTEM_ONLY` is set by the server for the accounts with the roles `AR_CONTROL`, `AP_CONTROL`, `INVENTORY`, `GRNI`, `VAT_INPUT`, `VAT_OUTPUT`, and it **never goes back to `ANY`** — not by clearing or changing the role. Read-only; it is not part of create or update.
- **`JournalEntryView.entryKind`** — `NORMAL`, `OPENING` (an entry that loads a position the business already had), and later `ACCRUAL`, `AUTO_REVERSAL`, `AUDIT_ADJUSTMENT`, `YEAR_END_CLOSE`. Show it where a journal entry is shown if useful (a badge for anything but `NORMAL`); a reversal keeps its original's kind.
- **New permission `ACCOUNTING.CONTROL_ADJUST`** — in `src/generated/permissions.ts` (53 now). Needed, besides `ACCOUNTING.POST`, to post a manual line on the receivables or payables account.

## The rule `POST /journal-entries` now enforces

| Line names… | Result |
|---|---|
| an ordinary account (`ANY`) | as before |
| inventory, goods-received-not-invoiced, VAT input / output | **`422 ACCOUNTING.ACCOUNT_SYSTEM_ONLY`**, for everyone — a super admin too, and with a party named. No exception. |
| the receivables account | needs **`customerId`** (and no `supplierId`) else **`422 ACCOUNTING.CONTROL_ADJUSTMENT_NEEDS_PARTY`**; then needs `ACCOUNTING.CONTROL_ADJUST` else `403 COMMON.FORBIDDEN` |
| the payables account | the same with **`supplierId`** |
| an account of another organization | unchanged: `422 ACCOUNTING.ACCOUNT_ORGANIZATION_MISMATCH` |

Without `ACCOUNTING.CONTROL_ADJUST` a line on the receivables or payables account is `403` **before** any rule message, so the error never says what kind of account an id is. The party named is trusted to exist for now (a party contract arrives with the open-items slice).

**Also new on `PUT /accounts/{id}`:** giving an account a control role (`AR_CONTROL`, `AP_CONTROL`, `INVENTORY`, `GRNI`, `VAT_INPUT`, `VAT_OUTPUT`) is refused with `409 ACCOUNTING.ACCOUNT_IN_USE` when the account already has journal lines — map the role to an account with no postings. An account that was a control account may still be given an ordinary role (it stays system-only). The chart-of-accounts screen should show the server's message; nothing else changes for it.

**The posting engine** (not an HTTP concern) now also refuses a posting to the inventory account from any document that does not move stock, so a mis-pointed tax code can no longer put VAT on inventory.

Nothing is written when any line is refused. The refusal message names the account and why.

## What I ask you to do

1. **Manual journal screen** (`accounting/journal/new`): today it offers every `postable` account. Please also leave out `postingRestriction === "SYSTEM_ONLY"` — a user cannot succeed with them. (A receivable or payable adjustment that names a customer / supplier needs a party field on the line; that is a design decision for the owner and not urgent — until then those two accounts are simply not offered.)
2. Show `422 ACCOUNTING.ACCOUNT_SYSTEM_ONLY` / `CONTROL_ADJUSTMENT_NEEDS_PARTY` with the server's message if they ever reach the form (an old page left open).
3. Optionally show a small "system account" marker on the chart-of-accounts screen for `SYSTEM_ONLY` rows, so a user understands why no manual posting is offered.

Opening stock is **not** a manual journal: it goes through an inventory opening-stock adjustment, which moves the stock ledger and the books together. The `OPENING_BALANCE` manual type can no longer carry an inventory line.

## Log

- 2026-10-21 · backend · OPEN — written with core plan 43 slice X0. Spec, types, permissions and the endpoint inventory are regenerated; `pnpm typecheck` passes. Not yet committed; the owner commits.
