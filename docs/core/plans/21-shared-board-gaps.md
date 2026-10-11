# Plan 21 — close the six open threads on the shared board

Status: **approved and built 2026-10-11** (owner: "go"). Build notes are at the end. Source:
`docs/shared/BOARD.md` threads F-001 … F-006, all from the web app's audits. Each was checked
against the code before this plan; the evidence is under each slice. Decisions were made on how
the business works and how established systems solve the same thing (owner instruction
2026-09-28: decide, do not hand back yes/no lists).

## Goal

The web app can show correct dates and money for warehouse staff, a correct statement balance for
any date range, the caller's own session, and "what is still owed / still to invoice" without
reading the whole history. No business rule changes; every change is additive to the contract
except one nullability correction.

## Slices, in order

| Slice | Thread | Size | Contract change |
|---|---|---|---|
| 21a | F-001 `asOf` nullable | 1 file | schema says `string \| null` |
| 21b | F-002 organization timezone/currency in `/me` | 2 files | + 2 fields |
| 21c | F-003 `current` flag on sessions | ~6 files | + 1 field; access token gains a `sid` claim |
| 21d | F-004 running balance on statements | 4 files | + 1 field per row |
| 21e | F-005 `paymentStatus` filter | 6 files | + repeatable query parameter on 3 lists |
| 21f | F-006 billed quantity and invoice status | ~10 files | + fields on delivery / goods-receipt lines and documents; + filter |

Out of scope: any `web/` change; a wrapper object around statements (breaking); customer-facing
statement printing; invoice reversal workflow; filtering by anything not named in a thread.

## 21a — F-001: `AccountBalanceView.asOf` is `@Nullable`

**Verified:** `AccountBalanceView(UUID accountId, Instant asOf, BigDecimal balance)`;
`LedgerReadService:61` passes the request's `asOf` through, null when the caller sent none; the
record's own javadoc says "`null` means everything, now".

**Decision: declare it nullable, do not fill it with "now".** The unbounded balance includes
entries dated in the future (a post-dated invoice); a balance "as of now" would silently exclude
them, changing the number. The nullable field says exactly what the code does.
`OpenApiTruthIT` already walks real responses, so the fix is proved by it.

## 21b — F-002: `/me.organization` carries `timezone` and `baseCurrency`

**Verified:** `MeController.OrganizationRef(UUID id, Code code, String name)`; it is built from
`OrganizationView`, which already has `baseCurrency` (String) and `timezone` (ZoneId).

**Decision: add both.** Knowing where you work needs no permission, and without it dates for
warehouse staff are shown in the wrong zone (web ADR-020). `timezone` is written as the zone id
string (`"Asia/Dhaka"`), `baseCurrency` as the ISO code.

## 21c — F-003: `SessionView.current`

**Verified:** `SessionView(id, device, lastSeenFrom, signedInAt, lastUsedAt, expiresAt)`; the
access token carries only `sub`, `typ`, `rlm` (`RsaTokenIssuer`), so the request cannot say which
session it belongs to. Matching on the `X-Device-Id` header was rejected: a second sign-in from the
same device makes two live families and the answer is ambiguous.

**Decision: a `sid` claim.** The access token carries the refresh family id of the session that
minted it (Auth0 and Okta both put a session id in the access token for the same reason).
- `TokenIssuer.issue(type, principalId, @Nullable sessionId)`; the two-argument form stays (tests,
  tokens with no session). `AuthenticatedPrincipal` gains `@Nullable UUID sessionId`.
- `AuthenticationService` passes the family id on login and on refresh (`Rotation` gains it).
- `GET /me/sessions` marks `current = (token.familyId == principal.sessionId)`. The family id is
  never exposed; only the boolean is.
- Tokens issued before the deploy have no `sid`; they expire in 15 minutes and show no current
  session until then (documented, harmless).
- Bonus not built here: ending the current session could be refused or warned server-side. The web
  app warns; the backend still allows it (signing yourself out is legitimate).

## 21d — F-004: `runningBalance` on every statement row

**Verified:** `SupplierStatementLine` and `CustomerStatementLine` have no balance; the SQL filters
by date inside each branch of the `UNION`, so rows before `from` are invisible to the web app.

**Decision: a `runningBalance` column per row, not an `openingBalance` wrapper.** It is additive
(a wrapper turns the bare array into an object — a breaking change for the one client), and it is
what a bank statement does. The ledger computes it with a window over the supplier's **whole**
history, then the date filter is applied to the outer query:

```sql
SELECT * FROM (
  SELECT ..., SUM(signed) OVER (ORDER BY occurred_at, reference) AS running_balance
  FROM ( <the existing UNION, without the date predicates, with signed = +credit | -debit> ) rows
) s
WHERE (:from IS NULL OR occurred_at >= :from) AND (:to IS NULL OR occurred_at <= :to)
ORDER BY occurred_at, reference
```

- Supplier: purchase `+credit`, payment `−debit`; positive = we owe the supplier.
- Customer: sale `+debit`, receipt `−credit`; positive = the customer owes us.
- The balance is over **the rows the statement shows**, so it always adds up on screen. Whether it
  also equals the control account while a reversed invoice exists is checked in the test below; if
  it does not, that is raised before building (it would be a statement-mislabels-a-reversal defect,
  guide §6 class).
- Ordering is the statement's own `(occurred_at, reference)`; `reference` is the unique entry
  number, so ties are impossible.
- One supplier's history is bounded; no index added. Measured with `EXPLAIN` in the slice.

## 21e — F-005: `paymentStatus` filter on the three payable/receivable lists

**Verified:** `GET /supplier-invoices`, `/direct-purchases`, `/sales-invoices` take no status;
`paymentStatus` is computed per page from the ledger (`summarizeAll`) because balances live in the
general ledger (rule 1) and the document tables cannot be joined to it (rule 4).

**Decision: repeatable `paymentStatus` (`UNPAID`, `PARTIALLY_PAID`, `PAID`), applied by filling the
page.** The service reads a chunk of 200 ids by the existing keyset, batch-computes their status,
keeps the matching rows, and repeats until it has `limit` rows or has scanned 2 000 documents. When
it stops at the scan cap with more history unread it returns a **short page with a non-null
`nextCursor`** pointing at the last row scanned — the cursor contract stays, the client simply asks
again. Open documents are mostly recent, so the common case is one request. Industry precedent:
filter-while-paging in Elasticsearch scroll and Stripe's `status` filters on lists.
- `paymentStatus` omitted = today's behaviour exactly.
- The scan cap is a constant with a test; a smaller cap would only add round trips, a larger one
  lengthens the worst request.
- Shared helper in `platform/api` is **not** created (one abstraction needs two implementations);
  the three services each own the small loop, and the repetition is called out for review.
- Tests: statuses mixed across more than one chunk; short page with cursor at the cap; cursor
  continues correctly; combined with `supplierId`/`customerId`; empty filter list.

## 21f — F-006: billed quantity and invoice status on deliveries and goods receipts

**Verified:** `DeliveryLineResponse` and the goods-receipt line response carry `quantity` only;
the billed total is already computed per line for the over-billing check
(`SalesInvoiceLineRepository.sumQuantityByDeliveryLineIds`,
`SupplierInvoiceLineRepository.sumQuantityByGoodsReceiptLineId`); a reversed delivery, and the
reversal itself, can never be billed.

**Decision:**
1. Each line gets `billedQuantity` (decimal string) — one batch query per page, not per line.
2. Each document gets `invoiceStatus`: `NOT_INVOICED`, `PARTIALLY_INVOICED`, `INVOICED`, or
   `NOT_BILLABLE` (a reversed document or a reversal). The web app hides "Record invoice" unless
   something is billable.
3. `GET /deliveries` and `GET /goods-receipts` take a repeatable `invoiceStatus` filter. Unlike
   payment status this lives wholly inside `sales` / `purchasing`, so it is a SQL condition on the
   keyset (`DocumentKeyset.idIn`-style subquery over the invoice lines) — no fill loop, no cap.
- Tests: raw-SQL-seeded documents in each state; the list filter pages correctly; a reversed
  delivery is `NOT_BILLABLE`; query count does not grow with the page.

## Files by path (summary)

- 21a: `accounting/api/view/AccountBalanceView.java`.
- 21b: `identity/internal/web/MeController.java` (`OrganizationRef`, its construction).
- 21c: `platform/api/security/TokenIssuer.java`, `AuthenticatedPrincipal.java`,
  `platform/internal/security/RsaTokenIssuer.java`, `JwtAuthenticationFilter.java`,
  `identity/internal/service/AuthenticationService.java`, `RefreshTokenService.java`,
  `identity/internal/web/SessionController.java`.
- 21d: `accounting/api/view/{Supplier,Customer}StatementLine.java`,
  `accounting/internal/service/LedgerQueryImpl.java`, the two `…StatementLineResponse` records.
- 21e: `purchasing/internal/service/{SupplierInvoice,DirectPurchase}Service.java`,
  `sales/internal/service/SalesInvoiceService.java` and their three controllers.
- 21f: `sales/internal/web/view/DeliveryResponse.java`, `DeliveryLineResponse.java`,
  `DeliveryService`, `DeliveryController`; the purchasing equivalents; the two line repositories.
- Tests (new or extended): `OpenApiTruthIT`, `MeIT`/`AuthenticationIT`, `RefreshTokenIT`,
  `StatementRunningBalanceIT`, `PaymentStatusFilterIT`, `InvoiceStatusIT`, plus the raw-SQL
  published-API tests for any `api/` method touched. Which of the nine they touch: 3 (trial
  balance unaffected — read only), 5 (no new writes), 6 (warehouse-scope reads re-checked on the new
  filter), 7 (no ledger writes). None of the nine is weakened.

## How the human verifies it by hand

```bash
# 21a / 21b — as the demo storekeeper
curl -s -H "Authorization: Bearer $T" $B/me | jq .organization              # now has timezone, baseCurrency
curl -s -H "Authorization: Bearer $T" "$B/ledger/accounts/$ACC/balance" | jq .   # asOf: null, documented as nullable
# 21c — two sign-ins, list sessions from one
curl -s -H "Authorization: Bearer $T" $B/me/sessions | jq '[.[] | {device, current}]'   # exactly one true
# 21d — a window that starts after the first document
curl -s -H "Authorization: Bearer $T" "$B/suppliers/$S/statement?organizationId=$O&from=2026-09-20" | jq '[.[] | {reference, amount, runningBalance}]'
psql -c "select sum(credit)-sum(debit) from accounting.journal_line jl join accounting.account a on a.id=jl.account_id where a.role='AP_CONTROL' and jl.supplier_id='$S'"   # = last runningBalance
# 21e
curl -s -H "Authorization: Bearer $T" "$B/sales-invoices?organizationId=$O&paymentStatus=UNPAID&paymentStatus=PARTIALLY_PAID" | jq '[.items[].paymentStatus] | unique'
# 21f
curl -s -H "Authorization: Bearer $T" "$B/deliveries?organizationId=$O&invoiceStatus=NOT_INVOICED" | jq '[.items[] | {deliveryNo, invoiceStatus}]'
```

## Open questions

None for the owner. Two things to verify while building, each raised before continuing if it goes
the wrong way: (1) 21d — that the statement's own rows add up to the control account in the
presence of a reversed invoice; (2) 21e — that a 2 000-document scan costs under ~50 ms on the demo
volume (measured, noted in the slice).

## Build notes (2026-10-11)

All six slices built, each mutation-checked (a broken variant failed its test).

- **21a/21b** as planned. `OpenApiTruthIT` now also reads `GET /ledger/accounts/{id}/balance`.
- **21c** as planned: `sid` claim, `AuthenticatedPrincipal.sessionId`, `SessionView.current`.
  `RefreshTokenService.startSession` returns the new session id; `issue` delegates to it.
- **21d — one change to the plan, found by the check the plan named.** A reversed invoice never
  appeared on the statement, so its running balance could not foot to the ledger (1 000 owed, never
  reduced). Both statements now carry the reversal as its own row: `documentType` `REVERSAL`, amount
  the reversed total, `settledDocumentType/Id` naming the document it reversed, and it subtracts.
  The last row's `runningBalance` equals `outstandingPayable` / `outstandingReceivable` (asserted).
  **Contract: `documentType` gains `"REVERSAL"`** — told to the web app in B-001.
- **21e** as planned, with one deviation from "no shared helper": the loop is one method,
  `DocumentKeyset.pageKeeping`, used by all three services — three copies of the same 25 lines was a
  second and third implementation. Chunk 200, scan cap 2 000. **Not measured** against 2 000 real
  documents (the plan's ~50 ms estimate is unverified); the cap bounds the worst request and
  `DocumentKeysetFillIT` proves the paging on 2 500 raw-SQL rows. Payment status is read twice for
  a filtered page (once to filter, once to build the response) — one ledger query each.
- **21f** as planned, plus **a defect found by probing and fixed:** `SupplierInvoiceService` accepted
  an invoice against a *reversed* goods receipt (AP posted for returned goods). The sales side had
  this closed since its audit; purchasing never did. New `PURCHASING.GRN_LINE_NOT_INVOICEABLE`
  (409); the receipt and its reversal are both refused. Reverse-then-invoice and invoice-then-reverse
  are now both closed; the race between a concurrent reverse and invoice is the same one sales has
  (reverse does not lock the lines) and is left as is.
  The invoice-status SQL (`INVOICE_BY_STATUS_SQL`) and the Java `Billing.statusOf` are two
  statements of one rule; the list tests compare them state by state.
