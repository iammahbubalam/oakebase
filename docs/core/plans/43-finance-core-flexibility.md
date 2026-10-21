# Plan 43 - Finance core: flexible posting, open items, returns, dimensions (so the books fit real businesses)

Status: **PROPOSED 2026-10-21 - stop for the owner's approval; no production code, test or migration is written.** Origin: the owner asked for accounting and analytics "much more robust and flexible, fitting 80-90 % of business cases, inspired by big ERP systems, with every corner case found". The study behind this plan is `docs/core/research/erp-corner-cases.md` (about 150 cases, each with how SAP, Oracle, Dynamics, NetSuite, Odoo and Tally handle it and what Oakebase does today). This plan is the set of **changes to the finance core** that study calls for. Plans 41 (financial foundations) and 42 (configuration) stay; plan 40 (analytics) reads the richer data.

> **Re-cut by `docs/core/architecture/04-universal-engines.md` (2026-10-21, proposed).** The features below stay; *how* they are built changes: each is a configuration of one of nine engines (document kernel, posting engine, open items, rules / expressions, approvals, recurrence, controls, query / layout, catalogs) instead of its own table, service and posting code. Section 4 of that document maps every item of this plan to its engine.

---

## 1. Why a separate plan, and why now

Plan 41 adds *new* things (expenses, statements, close). This plan **changes how the existing core works** - how sales, purchasing and inventory post, how money is matched to invoices, what a ledger line can carry. Three reasons it must come early:

1. **Seven defects and hard limits in code that already runs** (study section 1): a customer return is booked as *income*; a receipt must name exactly one invoice; a supplier bill must match a goods receipt at the same price; a sales invoice can only bill delivered stock; manual journals can post straight into control accounts; one account per role; no discounts.
2. **Rule 19 - an append-only ledger cannot be back-filled.** Currency amounts, tax codes, line due dates and validated dimensions added *later* would be missing on every line written before. Adding nullable columns *now* costs minutes; adding them in two years costs the history.
3. **Production is empty** (one organization and the administrator, as checked on 2026-10-20), so changing posting rules now needs no data repair.

## 2. Scope

**In (slices X0-X10):** ledger hardening and future-proof columns; account determination; financial dimensions; the open-item engine (bill-wise allocation); payment adjustments; returns, credit and debit notes; flexible invoice lines (charges, services, discounts, free goods, rounding, purchase price variance); period and correction refinements; cheque register; opening balances by open item; configurable numbering.

**Out (each its own later plan, none blocked by this design):** VAT engine and returns, multi-currency features and letters of credit, landed cost, production / BOM, payroll, pricing engine (dated price lists, quantity breaks), fixed-asset register, bank-statement reconciliation, attachments, inventory revaluation (value-only adjustments), intercompany and consolidation.

## 3. Design

### X0 - Ledger hardening and future-proof columns

- **Control accounts are system-only.** `accounting.account` gains `posting_restriction` (`ANY` | `SYSTEM_ONLY`). Receivable, payable, inventory, goods-received-not-invoiced and VAT control accounts (and the related-party controls of plan 41 F2c) are `SYSTEM_ONLY`: only their owning flows post to them. A manual journal to one is refused with `ACCOUNTING.ACCOUNT_SYSTEM_ONLY`, except receivable / payable / related-party adjustments by a holder of the new `ACCOUNTING.CONTROL_ADJUST` permission *with the party named* (so the sub-ledger stays whole). **Inventory has no exception**: stock value changes only through stock movements, which keeps test 10 (stock value = ledger) true by construction. Closes study finding 5.
- **New nullable columns on `accounting.journal_line`** (metadata-only `ADD COLUMN` on PostgreSQL; set at insert only, so `platform.forbid_mutation` is untouched): `transaction_currency varchar(3)`, `transaction_debit numeric(19,4)`, `transaction_credit numeric(19,4)`, `exchange_rate numeric(19,10)` (all four null, or all set) - *multi-currency ready*; `tax_code_id uuid`, `tax_base numeric(19,4)` (base requires code) - *VAT ready*; `due_on date` - *the due date of a receivable / payable line*, so instalments are several lines (supersedes plan 41 F5's entry-level column); `related_party_id uuid` (plan 41 F2c, same migration).
- **Universal party and traceability stamps** (architecture 04, E2 / E3): `journal_line.party_type` + `party_id` (the universal party reference; `customer_id` / `supplier_id` are back-filled into it and later retired), `journal_entry.posting_template_key` + `posting_template_version` and `journal_line.determination_rule_id` - so every line can say which template and which rule produced it. Rule 19: this cannot be learnt afterwards.
- **`accounting.journal_entry.entry_kind`** (`NORMAL` default, `ACCRUAL`, `AUTO_REVERSAL`, `AUDIT_ADJUSTMENT`, `YEAR_END_CLOSE`, `OPENING`): reporting can show "before / after audit adjustments" and exclude closing entries without string-matching source types.
- Each column's javadoc names the plan that fills it; a migration test proves existing rows are unchanged and the append-only triggers still fire.

> **Built 2026-10-21 (slice X0) - how the plan was realised, and where it differs.** The restriction is **derived, not chosen**: `AccountRole.isControl()` lists the six control roles (receivable, payable, inventory, GRNI, VAT input, VAT output), `account.posting_restriction` is stored, and a **database trigger** (`keep_control_accounts_system_only`) sets it for those roles and **never loosens it** - not by clearing or changing the role, not by an explicit `UPDATE` - so a manager of the chart cannot re-map a role to post by hand and map it back. `LedgerAccount` mirrors that (sticky), the trigger is the guarantee, and `LedgerColumnsIT` inserts every `AccountRole` by raw SQL and compares the two lists. The rule is enforced in `ManualJournalService` (the HTTP manual path) **inside the idempotent action**; the posting engine used by the owning flows is untouched. Order of refusal: the account's own rule first (`ACCOUNT_SYSTEM_ONLY`, or `CONTROL_ADJUSTMENT_NEEDS_PARTY` for a receivable / payable missing or mixing its party), then the permission (`403` without `ACCOUNTING.CONTROL_ADJUST`). Accounts of another organization are skipped by this check and refused by the engine as before (no new way to tell kinds of foreign accounts apart). **Deviations:** (1) the *party* tag is carried by the **universal reference** `party_type` + `party_id`, stamped by a `BEFORE INSERT` trigger from `customer_id` / `supplier_id` (so no code path can forget it, raw SQL included); `related_party_id` is a plain column for plan 41 F2c as the plan listed, and `party_type` accepts only `CUSTOMER` / `SUPPLIER` until F2c widens the CHECK and the enum together; (2) `entry_kind` is **derived** by the aggregate (`OPENING` for the opening source types, else `NORMAL`, a reversal inherits) - the other kinds are set by plans 41 (close) and 43 X7, which will extend the command then; (3) the unused new columns (currency, tax, `due_on`, template key / version, determination rule) are **in the schema with their CHECKs but not yet mapped or accepted by the command** - each is filled by the slice named in its comment, and mapping them now would be code with no user; (4) a **manual reversal** (`ManualJournalService.reverse`) still needs only `ACCOUNTING.POST`: it mirrors an existing entry and cannot choose amounts or accounts. `V10__accounting.sql` was **edited in place** on the owner's explicit command (2026-10-21); its line in `migration-baseline.sha256` was regenerated for that one file. Two existing tests that posted by hand to inventory / VAT were rewritten (`AccountingLedgerIT`, `BusinessDateLedgerIT`) - exactly the behaviour the slice forbids.
>
> **Audit round (`module-auditor`, sonnet) - 10 findings, 9 fixed, 1 deferred on purpose.** (1) **HIGH:** the first version refused only the *manual* path, so a tax code's `inputAccountId` (any uuid, set by a `CATALOG.TAX_CODE_MANAGE` holder) pointed at the inventory account made a supplier invoice debit it - stock value 12 000, ledger 13 800, test 10 broken, "true by construction" false. Fixed in the **posting engine**: `LedgerAccount.requirePostableFrom(sourceDocType)` lets inventory take a posting only from the six documents that move stock (`SourceDocType.movesStock`: delivery, goods receipt, direct purchase, stock adjustment, transit loss, opening stock; a reversal mirrors an entry that already passed), and a control account whose role was cleared takes nothing. **Known limit, recorded:** the *other* control accounts (receivable, payable, GRNI, VAT) can still be named by a tax code's account pointer - a configuration slip that predates X0 and only a tax-code manager can make; account determination (X1) validates every rule's account against its role at write time and retires those pointers. (2) a control role can no longer be given to an account that already carries lines (`ACCOUNT_IN_USE`) - otherwise the one-way "never loosens" rule could be gone round in the other direction. (3-4, 6) tests added: payable needs `CONTROL_ADJUST` (a mutant had survived), a replayed key returns the stored answer after the permission is gone (the javadoc claim is now proved), the weak `tax_base` assertion made real. (5) **deferred:** a named party's *existence* is trusted - accounting may not look into `customer` / `supplier`; the party contract (`PartyDirectory`, architecture 04 E3) arrives with X3 and the manual path will use it then; the javadoc now says so instead of claiming the ledger "stays whole". (7) the permission is checked before the party rule, so a caller without `CONTROL_ADJUST` learns nothing about an account id. (8-10) the error description, the over-claiming comments, the inventory doc and the access guide corrected.

### X1 - Account determination (posting rules)

Today every automated posting asks `requireAccountFor(organization, role)`: one account per role. Real businesses want *Milk sales* and *Ghee sales*, a cash account per shop, a bank account per bank, inventory per category.

- `accounting.posting_rule` (`role`, optional qualifiers `product_category_id`, `location_id`, `org_unit_id`, `customer_category`, `supplier_kind`, `payment_method`, `reason_code`, then `account_id`, status). All qualifiers null = the default rule, which is exactly today's role account, so nothing changes until the owner adds a rule.
- **Resolution:** the most specific matching rule wins (most qualifiers set; ties broken by a fixed precedence location > org unit > product category > party group > payment method > reason). Two active rules setting exactly the same conditions are refused when saved (`ACCOUNTING.POSTING_RULE_DUPLICATE`; built as such - ties between *different* condition sets are decided by the fixed precedence, so nothing else can be ambiguous). The rule's account must suit the role (revenue roles -> income accounts, inventory -> asset ...), be postable and active.
- **Published `AccountDetermination.resolve(organizationId, role, PostingContext)`**; every posting site (sales invoice, delivery, receipt, goods receipt, supplier invoice, payment, stock adjustments, vouchers) passes its context. A sales invoice's revenue becomes one line per resolved account (an invoice of milk and ghee posts to both). An ArchUnit rule makes the resolver the only way posting code finds an account.
- **Settlement accounts (plan 41 F1) become rules** on the `CASH` / `BANK` roles qualified by payment method and place, plus an explicit settlement account chosen on the document. F1 is absorbed here.
- **New roles** used by the slices below: `SALES_RETURNS`, `DISCOUNT_ALLOWED`, `DISCOUNT_RECEIVED`, `PURCHASE_PRICE_VARIANCE`, `ROUNDING`, `PAYMENT_FEES`, `WITHHOLDING_VAT_PAYABLE`, `WITHHOLDING_TAX_PAYABLE`, `BAD_DEBTS`, `INTERNAL_USE`, `SAMPLES`, `FREE_GOODS`, `UNBILLED_REVENUE`, `CHEQUES_IN_HAND`, `CHEQUES_ISSUED` (the `account_role_valid` CHECK, `AccountRole` and `StandardChart` kept in lockstep, as `StandardChartTest` enforces). New adjustment reasons `INTERNAL_USE` and `SAMPLE` route stock used in-house or given away to expense accounts instead of "inventory loss".
- **Transparency:** `GET /posting/resolve?organizationId&role&...` answers "which account would this post to, and which rule decided?" - the question an accountant asks first.
- Permission `ACCOUNTING.MANAGE_ACCOUNTS`. Error codes (as built): `POSTING_RULE_DUPLICATE`, `POSTING_RULE_ACCOUNT_UNSUITABLE`, `POSTING_RULE_ROLE_NOT_RULEABLE`, `POSTING_RULE_NEEDS_CONDITION`, `POSTING_RULE_ACCOUNT_UNUSABLE`, `POSTING_RULE_NOT_FOUND`.

### X2 - Financial dimensions

The ledger line already carries location, org unit, customer, supplier and (plan 41) related party. Businesses need more: cost centre, vehicle, route, campaign, department.

- `accounting.dimension` (code, name, value type `LIST` or `FREE_TEXT`, status; at most 8 per organization, a setting), `accounting.dimension_value` (code, name, optional parent - values can form a tree), `accounting.dimension_rule` (an account, an account range or a statement section -> each dimension `REQUIRED` / `OPTIONAL` / `FORBIDDEN`), `accounting.dimension_default` (a value filled in automatically from the location, org unit, customer, supplier or related party - "everything this van's driver records carries route R3").
- Values are stored in the existing `journal_line.dimensions jsonb` as `{dimensionCode: valueId}`, **validated at posting** (unknown dimension, archived value, required-but-missing, forbidden-but-present are refused with `ACCOUNTING.DIMENSION_REQUIRED` / `DIMENSION_FORBIDDEN` / `DIMENSION_VALUE_INVALID`) and indexed (`GIN jsonb_path_ops`).
- Vouchers and manual journals accept dimensions per line; documents of sales and purchasing get them through defaults. **Analytics reads these as ordinary dimensions** (plan 40 S7 custom dimensions now come from here, not from a setting).
- Permission `ACCOUNTING.MANAGE_ACCOUNTS`.

> **X1 build design (2026-10-21; the owner said "go for the next" - decisions below are mine, flagged so you can overrule any).** Four reviewable steps, each ending with the full suite green and a stop.
>
> - **X1a - the matcher (E4 core), `shared.rule`, no behaviour change.** A pure `DecisionTable<O>`: rows of *equality conditions on named context fields* -> an outcome; a field a row leaves out is a wildcard; the **most specific matching row wins** - specificity is the *number* of conditions, ties broken by a **fixed precedence of the field names** (the table is built with that list, highest first), so two matching rows are never equal; only an **exact duplicate** (same conditions) is refused when the table is built (`IllegalArgumentException`; `findDuplicate` names both rows so the owning module raises its own error - the project allows one exception type, so `shared` has none of its own); every match carries a sentence explaining itself. Pure Java, `BigDecimal`-free, no Spring, no `DomainException`. *Deviations from architecture 04 E4:* (a) conditions are equality + wildcard only - sets and ranges wait for their first user (a dimension rule or an approval policy), not built speculatively; (b) E4 said "equal-specificity overlaps are refused"; with a fixed precedence an overlap is *resolved*, as X1 above already specified, and only a true duplicate is refused; (c) it lives in a new `shared.rule` sub-package although `shared`'s package doc says "value types only" - the doc is updated to "value types and dependency-free pure logic".
> - **X1b - the rules and the resolver, `accounting`.** `accounting.posting_rule` (organization, `role`, the qualifiers `location_id`, `org_unit_id`, `product_category_id`, `payment_method`, `reason_code`, `account_id`, status, `@Version`), a unique index on the whole condition tuple, CRUD under `ACCOUNTING.MANAGE_ACCOUNTS` (the chart's administrators; a new permission can be split out later), the checks at save (account same organization, postable, active, **suitable for the role** - revenue roles -> income accounts, `INVENTORY` -> the inventory account only, a control role -> only its own control account, expense roles -> expense accounts; `POSTING_RULE_ACCOUNT_UNSUITABLE`, `POSTING_RULE_DUPLICATE`), and the published `AccountDetermination.resolve(organizationId, role, PostingContext)` returning the account **and** the rule id that chose it (or "default"). **No rule matching = today's behaviour exactly:** the account mapped to the role. `GET /posting/resolve` for the screen and for "why did it post there". *Deferred, recorded:* the party-group qualifiers (`customer_category`, `supplier_kind`) - no posting site has the data yet; they join when X3/X5 do.
> - **X1b built 2026-10-21.** As designed, with these points: the table is a **new file `V21__posting_rule.sql`** (a new table, so nothing already applied is edited); a partial unique index with `NULLS NOT DISTINCT` makes "same conditions" a database fact; **control roles take no rules** (`POSTING_RULE_ROLE_NOT_RULEABLE`) - the plan's "inventory per category" example is *not* delivered, because a second inventory account would have to be as system-only as the first and the stock-ledger-equals-books guarantee of X0 would then need a per-account reconciliation; recorded as a later step with its own test 10. `AccountRole.expectedType()` (checked against the standard chart) says what an account for a role must be. The resolver is `AccountDetermination.find / resolve(organizationId, role, PostingContext)` returning `Determination(accountId, ruleId?, explanation)`; with no rule it returns exactly what `LedgerQuery.accountFor` returns. A winning rule whose account has since become unusable **fails loudly** (`POSTING_RULE_ACCOUNT_UNUSABLE`), never silently falls back; and an account an active rule points at cannot be archived or made a heading. A rule on an org unit matches the **exact** unit (sub-unit matching waits for set conditions). Rule changes are audited. Unknown JSON fields are refused by the platform, so `PUT` cannot be tricked into changing a condition. Contract thread B-021.
> - **X1b audit round (`module-auditor`, sonnet) - no cross-organization leak, no HIGH; 4 MEDIUM and 7 LOW, all verified, all fixed except one documented.** (1) giving an account a control role while an active rule sends postings to it would have made the rule's account system-only and every posting in that situation fail - refused (`ACCOUNT_IN_USE`). (2) **a race**: a rule being saved and its account being archived could both pass their checks (a foreign key's lock does not conflict with a status `UPDATE`), leaving an active rule on an archived account - the rule path now locks the account `FOR SHARE` and archive / update lock it `FOR UPDATE` *before* asking whether anything depends on it; two real-thread tests prove each order. (3) the list's organization filter had no test that could fail - two organizations now. (4) **kept, documented:** with only a location named, an org-unit rule makes the resolver look up the location's *current* org unit (3 extra statements) - right for a posting made now, wrong for a late or reversing one (rule 19); **the X1c sites therefore pass the org unit their document was stamped with**, the lookup stays only as a fallback, and the quick-sale cost is measured against `PERFORMANCE.md` in X1c. Also: a null situation no longer throws; payment / reason codes are CHECKed trimmed and upper case; a repoint to the same account is a no-op (no version, no audit); an already-active rule answers `ALREADY_ACTIVE` before anything else; the default account is `LedgerQuery.accountFor`, not a copy of it; wrong comments and test gaps closed.
> - **X1c - posting sites move onto the resolver, one document per commit, each behind a golden journal test** that posts the document the old way and the new way on the same fixture and compares accounts, amounts, sides and stamps; order: stock adjustments (inventory's recipe), goods receipt, direct purchase, supplier invoice, supplier payment, delivery, sales invoice, customer receipt. The sales invoice groups its revenue lines by **resolved account** (so milk and ghee post to two accounts, and an organization with one revenue account still gets exactly today's single line). `purchasing.RequiredAccounts` and `sales.SalesRequiredAccounts` are deleted when their last caller moves. The `journal_line.determination_rule_id` stamp is filled.
> - **X1c progress.** *Done (2026-10-21): stock adjustments, counts and the transit write-off* (`inventory.StockJournal`). Method as designed: `StockPostingGoldenIT` was recorded from the code *before* the change (every adjustment reason plus a mixed count, the whole journal as text) and passed unchanged afterwards, as did the existing ledger, count, transfer and reconciliation (test 10) suites. The site asks `AccountDetermination` for each side with the movement's situation - its place, **the org unit the document was stamped with** (rule 19; a count opened before a reorganization keeps its unit - tested), its reason and its product's category - and groups lines by the accounts actually chosen, so with no rule there is one pair per recipe exactly as before and with rules a count may post several pairs in its one entry. New published `ProductQuery.categoriesOf` (one `IN` query). `JournalLineCommand` / `PostingLine` / `JournalLine` / `JournalLineView` gain `determinationRuleId`, stamped on the line and copied by a reversal's mirror - the first user of the column X0 added. *Remaining:* goods receipt, direct purchase, supplier invoice, supplier payment, delivery, sales invoice, customer receipt; then the independent audit of the whole of X1c.
> - **X1d - the fence.** An ArchUnit rule: outside `accounting`, nothing may call `LedgerQuery.accountFor` / `requireAccountFor`; the resolver is the only way posting code finds an account (this is also what closes the tax-code-pointer limit of X0 for the roles X1 covers).
> - **Roles.** The fifteen new roles of the paragraph above are **added with the slice that first posts to one** (X5 `SALES_RETURNS`, X6 discounts and variance, X4 fees and withholding ...), not now: a role with no poster is dead weight and a chart account nobody uses. `StandardChartTest` keeps the lockstep when each arrives.

### X3 - The open-item engine (bill-wise allocation)

The heart of the plan. It replaces "one payment names exactly one document" with explicit **bill-wise** matching - the model Tally users know (New Ref, Against Ref, Advance, On Account) - while keeping the owner's original requirement from plan 13: *no automatic allocation, ever; the user sees and decides which money closed which invoice*. The screen may *suggest* oldest-first; nothing is applied silently.

- **Open item** = a receivable or payable line (control account, party, document, amount, due date). An invoice with instalment terms has several. **Outstanding** = amount - Σ allocations (never stored, rule 1).
- **Allocation** = a match between a debit item and a credit item of the **same party and control account**, with an amount: `accounting.allocation` (party, control account, debit line, credit line, amount, kind `APPLY` / `UNAPPLY`, `unapply_of_id`, who, when) - append-only. An allocation is pure matching: it moves no money and posts nothing. Existing `payment_allocation` rows are copied into it by the migration (production has none) and `LedgerQuery` reads the new table; the old one stops being written.
- **What becomes possible:** one receipt for many invoices; many receipts for one invoice (already true); an **advance / on-account** receipt before any invoice; an **overpayment** left as credit; applying an old credit or advance to a new invoice later; **unapplying** a mistake (a compensating row, audited); a **refund** of a credit balance (a sales / purchasing document paying money back, allocated to the credit); **instalment terms** (`accounting.payment_term`: lines of percent + days, published to sales and purchasing, which split the receivable / payable lines and set `due_on`).
- **Split tender:** a customer receipt carries tender lines (`customer_receipt_tender`: settlement account / method, amount, reference); one entry debits each settlement account and credits the customer once. Quick sale accepts several tenders (part cash, part bKash).
- **Who does what** (the owner's rule that receipts and payments belong to sales and purchasing): customer receipts, refunds and customer allocations are sales documents and endpoints (`POST /customer-receipts` with an `allocations` list; `POST /customer-allocations`; `POST /customer-refunds`); the supplier side mirrors in purchasing; **accounting owns the engine and the rules** (`PaymentAllocationService` grows into it). Permissions stay `SALES.RECEIVE` and the purchasing payment permission.
- **Concurrency:** both items are locked in id order (`SELECT ... FOR UPDATE` on the lines - allowed on append-only rows, the trigger fires only on update / delete), so two clerks cannot over-allocate one invoice; tested with real threads (test 4's pattern).
- **Reads:** open items, aging, statements and DSO / DPO come from here (absorbs plan 41 F5's `OpenItemQuery`). Customers or suppliers with a *credit* balance appear as such in aging and on statements.
- Error codes: `ALLOCATION_PARTY_MISMATCH`, `ALLOCATION_ACCOUNT_MISMATCH`, `ALLOCATION_EXCEEDS_OPEN`, `ALLOCATION_ALREADY_UNAPPLIED`, `TENDER_TOTAL_MISMATCH`, `PAYMENT_TERM_INVALID` (existing `ALLOCATION_EXCEEDS_REMAINING_BALANCE` is kept as the name for the invoice side).

### X4 - Payment adjustments (fees, discounts, withholding, write-off, rounding)

- A receipt or payment may carry **adjustment lines**: `FEE` (bKash, bank, card charges), `DISCOUNT_ALLOWED` / `DISCOUNT_RECEIVED` (early payment), `WITHHOLDING_VAT` / `WITHHOLDING_TAX` (VAT and tax deducted at source - VDS / TDS), `ROUNDING`, `WRITE_OFF`. Each posts to its role's account (X1); the invoice is cleared by the *full* amount.
  - *Customer pays 4 985 by bKash for a 5 000 invoice, fee 15:* Dr bKash 4 985, Dr fees 15 / Cr receivable 5 000 - the invoice is fully paid.
  - *Pay a supplier 9 500 on a 10 000 bill, VDS 500:* Dr payable 10 000 / Cr bank 9 500, Cr VDS payable 500.
- **Tolerance:** differences within `accounting.payment.writeoff_tolerance` (amount and percent, a setting) can be written off by the clerk; above it needs `ACCOUNTING.WRITE_OFF` and, by default, approval.
- **Bad-debt write-off** of a whole invoice: an adjustment-only document (no money) - Dr bad debts / Cr receivable, allocated to the invoice; approval required.
- Withholding *rules* (rates, thresholds, certificates, returns) belong to the VAT plan; this slice only makes the posting possible and correct.

### X5 - Returns, credit notes and debit notes

Fixes study finding 1 and un-defers "returns and credit notes" (CLAUDE.md's deferred list) because daily returns are normal in this business.

- **Sales return / credit note** (sales): references the original invoice lines (or the delivery lines of a delivery not yet invoiced), the quantity, the **condition** - `RESTOCK`, `DAMAGED`, `EXPIRED` - the receiving place, a reason; the price defaults to the original net price and can only go down with permission.
  - Revenue: Dr sales returns / Cr receivable (a credit item, applied to the invoice or refunded or left on account - X3).
  - Stock, `RESTOCK`: a return movement **at the original delivery cost** (traceable through the delivery line), Dr inventory / Cr COGS. `DAMAGED` / `EXPIRED`: no stock back (or into a quarantine place); the cost moves from COGS to inventory loss, so COGS shows only goods the customer kept.
- **Settling the credit with a customer who already paid** - three ways, all linked to the original sale: (1) **refund** in cash / bank / wallet (a customer refund allocated to the credit note, X3); (2) **exchange / replacement**: the credit note and a new sale in **one counter step**, the credit paying the new invoice - the customer pays only a positive difference, a negative one is refunded or left on account; (3) **keep as credit**: the credit note stays on the customer's account and is applied to a later invoice (X3). The statement shows sale -> credit note -> refund / new sale / credit used.
- **Price-only credit note** (overcharge) and **debit note** (undercharge) without goods.
- **Sale or return:** the daily "unsold milk comes back" flow is a return against yesterday's deliveries; a screen can take a whole route's returns at once.
- **Purchase return / debit note to the supplier** (purchasing): references goods-receipt lines, stock out, Dr payable (a debit item applied to the supplier's bill or refunded) / Cr inventory; a supplier's price credit without goods.
- **The old path is closed:** a plain stock adjustment with reason `CUSTOMER_RETURN` is no longer accepted (existing rows stay as history; a data-quality note lists them so the accountant can correct their effect once with a journal).
- Permissions `SALES.RETURN`, `SALES.CREDIT_NOTE_PRICE`, `PURCHASING.RETURN`; approval thresholds as settings (plan 42).

### X6 - Flexible invoice lines

- **Product kind** in the catalog: `STOCKED` (default, today's behaviour), `SERVICE`, `NON_STOCK`.
- **Sales invoice charge lines:** a line comes either from a delivery line (today) or is a **charge** - a service or non-stock product (delivery charge, installation, labour) with quantity and price, no stock; `delivery_line_id` becomes nullable with a CHECK tying it to the line's source. Revenue account by account determination.
- **Discounts:** each line carries gross, discount (amount or percent) and net; an invoice-level discount is spread over the lines so analytics keeps a correct net per product. Posting policy (setting): discounts to `DISCOUNT_ALLOWED` (visible in the P&L, default) or netted from revenue.
- **Free goods and samples:** a line flagged `FREE` (price zero, reason); its cost can be moved from COGS to the free-goods / promotion account (setting), so margins are not distorted.
- **Cash rounding:** invoice totals rounded to the nearest 1 or 0.5 taka (setting), the difference to `ROUNDING`.
- **Supplier invoice service lines** (purchasing): a line comes from a goods-receipt line (today) or is a **service / expense line** with an expense account (rent bill, transport bill, electricity on credit); `goods_receipt_line_id` becomes nullable with the same kind of CHECK.
- **Purchase price variance:** a supplier invoice price different from the received cost is accepted within `purchasing.match.price_tolerance_pct` (plan 42), the difference posted to `PURCHASE_PRICE_VARIANCE`; beyond it, refused as today (or accepted by `PURCHASING.APPROVE`).

### X7 - Period and correction refinements

- **Two-step period close:** a period can be **operations-closed** (sales, purchasing and inventory documents refused; accounting vouchers and journals still allowed) before it is **closed**. Lets shops start the new month on the 1st while the accountant adjusts until the 7th. Plan 41 F8's month close gains the step.
- **Audit adjustments:** after year-end, period 12 can be reopened under plan 41 F8's rules for entries of kind `AUDIT_ADJUSTMENT` only; statements can show figures before and after them. **No thirteenth period** (decision D-X5).
- **Auto-reversing accruals:** a manual or recurring journal can carry `reverse_on` (default: the first day of the next period); a job posts the reversal idempotently.
- **Reversal date:** reversing a document or a journal whose period is closed posts the reversal on the first open date (or a chosen later date), linked to the original.
- **Revenue at delivery or at invoice** (setting `sales.revenue_recognition`, default `AT_INVOICE`): with `ACCRUE_UNBILLED`, the month-end close proposes an auto-reversing accrual for goods delivered but not invoiced (Dr unbilled revenue / Cr revenue), contributed by `sales` as a close check with an amount.

### X8 - Cheque register

- `accounting.cheque` (direction `RECEIVED` / `ISSUED`, number, bank, branch, amount, **cheque date - may be in the future (post-dated)**, party, the receipt or payment it belongs to, status, settlement account) and append-only `cheque_event`.
- **Received:** a receipt tendered by cheque posts Dr *cheques in hand* / Cr receivable; *deposit*, then *clear* (Dr bank / Cr cheques in hand). **Bounce:** the allocation is unapplied (X3), Dr receivable / Cr cheques in hand, plus an optional bounce charge to the customer or to expense. Post-dated cheques cannot be deposited before their date without a warning acknowledged.
- **Issued:** a supplier payment by cheque posts Dr payable / Cr *cheques issued*; *clear* moves it to the bank. The outstanding-cheques list is the first half of a bank reconciliation.
- `CHEQUE` is added to the purchasing payment methods (sales already has it).
- Status changes are accounting-department work: `ACCOUNTING.CHEQUE_MANAGE`.

### X9 - Opening balances by open item (go-live migration)

Extends the existing go-live importer (`scripts/import`, check-then-apply, idempotent) and its endpoints:
- **Open invoices** of customers and suppliers with their original number, date, due date, amount and outstanding - posted as `OPENING` entries with one receivable / payable line per item (and due date) against opening-balance equity, so **aging is right on day one**.
- Opening balances per settlement account (each bank, wallet, till); per related party (plan 41 F2c); the rest of the trial balance; **month-by-month P&L for a mid-year go-live**, posted into the past periods of the current year so this year's comparisons work.
- Opening stock gains batch and expiry columns.
- A reconciliation report after loading: trial balance = the one supplied; Σ open items = receivable / payable controls; stock value = inventory account.

### X10 - Configurable document numbering

`platform.document_sequence` already keys on a scope and a period. Settings (plan 42) per series: scope `ORGANIZATION` or `LOCATION`, reset `NEVER` / `FISCAL_YEAR` / `CALENDAR_YEAR`, a pattern (`{LOC}-INV-{FY}-{SEQ:5}` -> `MIR-INV-2627-00001`). Numbering stays gapless; a change takes effect only from the next fiscal year, so no number can repeat.

---

## 4. What changes in plans 40 and 41

| Plan | Change |
|---|---|
| 41 F1 settlement accounts | **absorbed into X1** (settlement rules); F1 drops out of plan 41 |
| 41 F5 open items and aging | **absorbed into X0 / X3** (due date on the line, the open-item engine); F5 keeps only the aging endpoints, now reading X3 |
| 41 F8 close | gains the operations-close step (X7) and the unbilled-revenue accrual check |
| 41 F2 / F2b vouchers | accept dimensions (X2) and use account determination (X1) |
| 40 analytics | credit notes, discounts, free goods, charges, several revenue accounts, dimensions, aging by line due date and instalments become data the packs read; 6 KPIs move from "deferred" (R3) to "plans 41 / 43" (R2) |

## 5. Slices (one at a time, each ends with a stop)

| Slice | Content | Est. |
|---|---|---|
| **X0** | Control-account restriction + `CONTROL_ADJUST`; journal-line columns (currency, tax, `due_on`, related party); `entry_kind`; migration test | 2 d |
| **X1** | Posting rules, resolver, every posting site migrated, new roles and reasons, `resolve` endpoint, ArchUnit rule | 4 d |
| **X3** | Open-item engine: allocation table and migration, many-to-many, advance / on-account, unapply, refunds, payment terms and instalments, split tender, quick sale, aging and statements | 6 d |
| **X5** | Sales returns and credit notes (restock / damaged / expired), price notes, debit notes, purchase returns, closing the old return path | 6 d |
| **X6** | Product kinds, charge lines, discounts, free goods, cash rounding, supplier service lines, purchase price variance | 4 d |
| **X4** | Payment adjustment lines, tolerance, bad-debt write-off | 2.5 d |
| **X2** | Financial dimensions, rules, defaults, validation, analytics hook | 3 d |
| **X7** | Operations close, audit adjustments, auto-reversing accruals, reversal date, revenue-recognition policy | 2.5 d |
| **X8** | Cheque register | 3 d |
| **X9** | Opening balances by open item, importer extensions, reconciliation report | 3 d |
| **X10** | Configurable numbering | 1.5 d |

About **37 working days**, less about 4 days absorbed from plan 41 (F1, most of F5): net about **33**.

## 6. The whole programme, in releases (so value arrives early)

| Release | Contents | Owner gets | Approx. |
|---|---|---|---|
| **A - Books you can trust** | plan 42 C0-C1; plan 43 X0, X1, X3, X5; plan 41 F0, F2 / F2b, F4 | correct returns, advances, multi-invoice receipts, expenses, real profit and loss | 6-7 weeks |
| **B - The owner's window** | plan 40 S0-S3; plan 41 F8a | the overview screen, sales / profit / customer / branch analytics, month-end close | 4-5 weeks |
| **C - Money in detail** | plan 43 X4, X6, X8, X9; plan 41 F2c | discounts, charges, cheques, fees and withholding, shareholder accounts, a clean go-live | 4-5 weeks |
| **D - Control and planning** | plan 41 F8b, F3, F7, F4b; plan 43 X2, X7, X10; plan 40 S4-S5 | quarter / year close, recurring costs, tills, custom statements, dimensions, inventory and purchasing analytics | 4 weeks |
| **E - Full analytics** | plan 40 S6-S10 | finance analytics, saved reports, targets, alerts, exports, hardening | 4 weeks |

In total about **22-25 weeks** of solo backend work, with the web in parallel. That is the honest size of "fit 80-90 % of businesses"; the release order puts the corrections and the owner's screen first.

## 7. Tests and the ten

- **#2, #3, #9, #10 extended** with returns (restock and damaged), discounts, charges, fees, withholding, refunds, advances, instalments and cheques: stock still equals the ledger, the trial balance is still zero, an end-to-end cycle with every new document still balances.
- **#4 (concurrency):** two clerks allocating the last open amount of one invoice; two returns against the last returnable quantity; a cheque bounced while being allocated.
- **#5 (idempotency)** on every new document; **#6 (authorization negative)** for every new endpoint by place; **#7 (immutability)** on the allocation, cheque-event and journal tables; **#8 (closed period)** with operations-closed periods.
- New: control accounts refuse manual journals; posting-rule precedence and ambiguity; every posting site uses the resolver (ArchUnit); dimension validation; Σ open items = control account per party; allocations never over-allocate; unapply restores; aging buckets by line due date; return cost equals the original delivery cost; the old `CUSTOMER_RETURN` adjustment is refused; numbering never repeats across a pattern change; the migration copies every old allocation.
- Mutation checks on every new guard, as in plan 38.

## 8. How the owner verifies by hand (the key scenarios)

1. **Return:** deliver 10 litres to a shop and invoice them; tomorrow the shop returns 3 (restock) and 1 (spoiled). The credit note reduces the shop's balance by 4 litres' value; stock rises by 3 at yesterday's cost; COGS falls by 3 litres' cost and 1 litre's cost moves to inventory loss; the profit and loss shows *sales returns*, not *inventory gain*.
2. **Advance and several invoices:** a customer pays 20 000 before ordering (on account); two invoices of 8 000 and 15 000 follow; apply the advance to the first and 12 000 of it plus a new 3 000 receipt to the second; the statement shows exactly which money closed which invoice; unapply one allocation and see it reopen.
3. **Split tender with a fee:** a counter sale of 1 000 paid 600 cash and 400 bKash, bKash fee 6: cash +600, bKash +394, fees +6, the invoice fully paid.
4. **Supplier service bill and price difference:** enter the monthly transport bill on credit (no goods receipt); invoice a received item at 2 % above the receipt cost: the difference goes to purchase price variance.
5. **Account determination:** add a rule "milk category -> 4110 Milk sales"; invoice milk and ghee together: two revenue lines, one per account; `GET /posting-rules/resolve` explains why.
6. **Control account:** try a manual journal to Accounts Receivable without a customer - refused; to Inventory - refused for everyone.
7. **Cheque:** receive a post-dated cheque, deposit it after its date, bounce it: the invoice is open again and the bounce charge is on the customer.

## 9. Risks

| Risk | Mitigation |
|---|---|
| Changing code that already posts real money | Production is empty today; each slice keeps the old behaviour as the default (posting rules default to the role account; discounts default off; product kind defaults to stocked); reconciliation tests on every slice. |
| Quick sale gets slower (it is the serialized hot path) | Tender lines and determination add in-memory work and one indexed read; measured against `PERFORMANCE.md` in X1 and X3. |
| The allocation migration loses a link | Copy, then a test comparing every old allocation to the new rows; the old table kept read-only until verified. |
| Account determination becomes a maze | Most-specific-wins with ambiguity refused at save time; the `resolve` endpoint explains every decision; a report lists all rules. |
| Too many options for a small business | Every option defaults to today's behaviour; feature switches (plan 42) hide what is not used. |

## 10. Deviations to record on approval

1. **Returns and credit notes, discounts and service items leave the deferred list** (CLAUDE.md "Do not expand scope"; spec section 20).
2. **The plan-13 rule "one payment names exactly one document" is refined, not abandoned:** allocation stays explicit and visible (never automatic), but one payment may now settle several documents, and money may sit on account.
3. **New nullable columns on `journal_line`** and `journal_entry.entry_kind`; **control accounts become system-only** for manual journals.
4. **Account determination** replaces the one-account-per-role lookup (the role account remains the default rule).
5. **Supplier invoices may differ from the receipt price** within a tolerance (plan 12 refused any difference); **sales invoices and supplier invoices may carry lines with no delivery / goods receipt**.
6. **New allocation table** superseding `payment_allocation` for writes.

## 11. Decisions for the owner (defaults; "go" accepts all)

| # | Decision | Default |
|---|---|---|
| D-X1 | Do plan 43, starting with X0, X1, X3, X5 (release A) | **yes** |
| D-X2 | Allocation is always explicit (the screen may suggest oldest-first, never applies by itself) | **yes** (keeps the owner's plan-13 rule) |
| D-X3 | Advances and credit balances stay on the receivable / payable control account per party (shown as credit balances), not a separate "advances" account | **yes** (simpler; a statement layout can present them separately) |
| D-X4 | Discounts post to a *discount allowed* account (visible in the P&L) rather than reducing revenue silently | **yes** (a setting) |
| D-X5 | No thirteenth period; audit adjustments go into a controlled reopen of period 12, flagged | **yes** |
| D-X6 | Revenue recognised at invoice; optional month-end accrual for delivered-not-invoiced goods | **yes** (a setting) |
| D-X7 | Returned goods come back at their original delivery cost | **yes** |
| D-X8 | Inventory can never be posted by a manual journal, not even by an administrator | **yes** |
| D-X9 | Price tolerance on supplier invoices 2 % (a setting); above it needs `PURCHASING.APPROVE` | **yes** |
| D-X10 | Up to 8 financial dimensions per organization | **yes** (a setting) |
| D-X11 | Cheque register in accounting; receipts and payments by cheque stay sales / purchasing documents | **yes** |
| D-X12 | Ship in releases A-E (section 6) | **yes** |
