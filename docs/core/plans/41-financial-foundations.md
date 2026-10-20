# Plan 41 - Financial foundations: expenses, statements, cash, aging (module shown as "Finance & Accounting")

> **Owner, 2026-10-21:** the module is shown to users as **"Finance & Accounting"** (the code name stays `accounting`, because the `ACCOUNTING.*` permission codes are part of the published API). **Forward-looking finance (planning) is not planned now**: budgets (F6 below), cash forecast and runway, rolling forecasts, bank-loan and interest management and what-if analysis are parked in `docs/core/BACKLOG.md` -> "Deferred phases" -> *Finance (planning)*. This plan keeps the *recording* side only.

Status: **PROPOSED 2026-10-20, extended 2026-10-21 (month / quarter / year close, customisable statement layouts, date pickers) - stop for the owner's approval; no production code, test or migration is written.** Companion to plan 40 (analytics). Origin: the owner asked what the financial module needs so that revenue, profit, cost, daily and fixed expenses, cash and credit can be seen. This plan is the answer: it lists what the books lack today, what to build, and in what order. **Owner's decision, 2026-10-21: everything about money lives inside `accounting`, like one accounting department that handles all of it - there is no separate expense module.** (An earlier draft proposed one; section 12 records why it was dropped.)

> **Re-cut by `docs/core/architecture/04-universal-engines.md` (2026-10-21, proposed).** The features below stay; *how* they are built changes: each is a configuration of one of nine engines (document kernel, posting engine, open items, rules / expressions, approvals, recurrence, controls, query / layout, catalogs) instead of its own table, service and posting code. Section 4 of that document maps every item of this plan to its engine.

---

## 1. The dividing line between "books" and "insight"

The owner said "some of these are accounting module tasks". They are. The rule that settles every item:

> **If an accountant or auditor must be able to reproduce the number from the books and sign it off, it belongs to `accounting` (or the module that records the documents behind it). If it is a question the owner asks *of* the books - slice it, compare it, trend it, target it, alert on it - it belongs to `analytics`.**

| | Owner | Examples |
|---|---|---|
| **Money documents of the finance department** | `accounting` | expense voucher, recurring cost, till session, cash transfer, budget |
| **Trade documents** (money is one step of a sale or a purchase) | `sales`, `purchasing` | customer receipt (also created inside a quick sale, in the same transaction as the order, delivery and invoice), supplier payment |
| **Books** (what the numbers legally are) | `accounting` | chart of accounts and classification, posting, periods and year-end close, income statement, balance sheet, cash-flow statement, trial balance, general ledger, open items and aging, settlement accounts |
| **Insight** (how to read the books) | `analytics` (plan 40) | KPIs, ratios, trends, comparisons, break-even, cash runway, branch league tables, budget variance, targets, alerts, forecasts |

Analytics *consumes* the statements, open items and budgets through its inverted `MetricPack` contract; it never recomputes accounting rules, and it never posts.

**What "all money inside accounting" means here.** Every *new* money document is an accounting document: expenses, recurring costs, till counts, cash transfers, budgets. Customer receipts and supplier payments keep being *created* by sales and purchasing - a receipt is one step of selling (a quick sale creates the order, the delivery, the invoice and the receipt in one transaction, and a payment is allocated to an invoice) - but they post into accounting as they always have, and **the accounting department sees every money movement in one place**: the cash book, the statements, the open items. The finance screen can list receipts and payments beside expenses without moving their code. Moving receipts and supplier payments into `accounting` would be a separate, large refactor of the sale and purchase flows; **the owner decided on 2026-10-21 to keep them where they are** (decision D-F9): they are work done by the sales and purchasing departments, not by the accounting department, and the owner may later put approval steps on purchasing without involving accounting.

---

## 2. Audit of the financial side today

Measured at commit `8b73d00`.

| # | Sev | Finding | Evidence |
|---|---|---|---|
| F-A1 | **HIGH** | **Operating expenses have no document.** The only way to record rent, salaries, fuel or a daily expense is a manual journal entry by someone with `ACCOUNTING.POST`. There is no payee, no payment method, no per-branch cash-out screen. | endpoint list (`/journal-entries` is the only write); no `expense` code or table |
| F-A2 | **HIGH** | **The default chart has three expense accounts**: Cost of Goods Sold, Inventory Loss, Depreciation Expense. No rent, payroll, utilities, transport, marketing, bank charges, miscellaneous. Net profit cannot even be represented without the owner building a chart first. | `StandardChart.LINES` |
| F-A3 | **HIGH** | **No financial statements.** The only statement is a trial balance by fiscal year. No income statement, balance sheet or cash-flow statement; no general-ledger report with running balance; no by-place views. | `LedgerQuery`, ledger endpoints |
| F-A4 | **HIGH** | **Accounts carry no classification** beyond `account_type` (ASSET, LIABILITY, EQUITY, INCOME, EXPENSE) and an optional posting role: no statement section (current vs non-current, operating vs finance cost), and no **cost behaviour** (fixed / variable), so fixed-cost analysis, contribution margin and break-even are impossible. | `V10` account columns |
| F-A5 | **HIGH** | **Closing is a flag, not a process.** (1) Nothing ever closes a *fiscal year*: the year has a status column but no code sets it. (2) Closing a month (`FiscalPeriod.close`) only flips the status: **no checklist, no order rule** (month 5 can close while month 3 is open), **no audit entry on close** (reopen is audited, with no reason), and `closePeriod` still carries the comment *"Phase 4 must add: refuse if any purchasing/sales document dated in this period is still unposted"* - never done. (3) There is **no quarter** at all. (4) No closing entry: `CURRENT_YEAR_EARNINGS` and `RETAINED_EARNINGS` exist as roles but nothing posts to them. (5) No evidence of what was reported: nothing freezes the statements at close, so a later correction silently rewrites history. | `FiscalPeriod.close/reopen`, `FiscalCalendarService.closePeriod`, `FiscalYear` (no close operation), grep for `FiscalStatus.CLOSED` |
| F-A6 | MED | **No receivable / payable aging and no invoice due date.** Supplier invoices have `due_date`; sales invoices do not; journal entries carry no due date for either. "Who is overdue" cannot be answered (`BACKLOG.md` records the want). | `V13`, `V14`, `V10` |
| F-A7 | MED | **Cash is one pot.** `account_role_unique` allows exactly one `CASH` and one `BANK` account per organization; `MOBILE_BANKING` posts to `BANK`; bKash / Nagad / Rocket balances and per-shop tills cannot be told apart except by place stamps on lines. | `SalesRequiredAccounts.requireSettlementAccount`, `V10` |
| F-A8 | MED | **No till reconciliation.** Nothing compares the cash a shop should hold with the cash counted; over / short has no account. | no document, no role |
| F-A9 | MED | **No budgets.** Nothing to compare actual spend or revenue with; the spec lists budgets as out of V1. | spec section 9 |
| F-A10 | LOW | **Supplier payments and supplier invoices carry no place**, so cash-out and payables cannot be seen by branch. | `SupplierPaymentService` posts `null, null` |
| F-A11 | INFO | **Items that would raise KPI accuracy but are bigger decisions**: returns and credit notes, discounts, VAT, bad-debt write-off, customer deposits and supplier advances, a fixed-asset register with depreciation runs, bank reconciliation, payroll / HR, multi-currency, landed cost. Not in this plan (section 9). | `PROGRESS.md` deferred list |
| F-A13 | **HIGH** | **No way to account for shareholders' and other related parties' money person by person.** Capital, loans from shareholders, advances to shareholders or staff, drawings and their settlement can only be posted as manual journals to shared accounts. `journal_line` can tag a customer or a supplier but not a shareholder, so nobody can print "what does shareholder X owe or is owed", capital owed by shareholders who have not yet paid, or net a loan against an advance. | `V10` (`customer_id` / `supplier_id` only; `journal_line_one_partner`) |
| F-A12 | MED | **Statements will be fixed in shape.** Every business reads its profit differently (a management P&L with contribution margin, a different grouping of expenses, its own subtotals); a hard-coded income statement forces a code change for each. Customisation must be data (statement layouts), not code. | design of F4 |

Production holds no ledger data to migrate: on 2026-10-20 its database contained one organization and the bootstrap administrator only. Development databases are rebuilt with `make fresh`. The changes below therefore need migrations that are *safe and forward-only* (project rule), but no data-repair work.

---

## 3. Scope

**In (slices F0-F8):** account classification and a proper operating chart; settlement accounts; the expense voucher, recurring costs and recurring journals; the three statements, the general ledger and place views, **with range / as-of / fiscal date pickers and customisable statement layouts**; open items and aging with due dates; budgets; till sessions and cash transfers; **month-end, quarter-end and year-end close with checklists, approvals, frozen close packs and controlled reopening**. Business policies (which checks block, grace days, second approver, pack contents) are **settings** from plan 42, not code.

**Out:** everything in section 9 (returns, discounts, VAT, ...). Also out: bank-feed import, approval workflows beyond one optional threshold, attachments (there is no file storage), multi-currency.

---

## 4. Design

### F0 - Account classification and the operating chart

Additive migration on `accounting.account`:

```sql
ALTER TABLE accounting.account ADD COLUMN statement_section varchar(30);
ALTER TABLE accounting.account ADD COLUMN cost_behavior       varchar(10);
-- CHECK statement_section IN (
--   'REVENUE','OTHER_INCOME','COST_OF_SALES','INVENTORY_ADJUSTMENT','OPERATING_EXPENSE','DEPRECIATION','FINANCE_COST','INCOME_TAX',
--   'CURRENT_ASSET','NON_CURRENT_ASSET','CURRENT_LIABILITY','NON_CURRENT_LIABILITY','EQUITY')
-- CHECK cost_behavior IN ('FIXED','VARIABLE','MIXED')   -- meaningful for expense sections; NULL = unclassified (a data-quality KPI)
-- CHECK the section agrees with account_type (INCOME -> REVENUE|OTHER_INCOME, EXPENSE -> COST_OF_SALES|INVENTORY_ADJUSTMENT|OPERATING_EXPENSE|DEPRECIATION|FINANCE_COST|INCOME_TAX, ASSET -> CURRENT_ASSET|NON_CURRENT_ASSET ...)
```

- The enum values are *accounting vocabulary* (standard statement lines), not business-defined types, so rule 20 is respected.
- A one-off update in the same migration classifies existing accounts from their role (cash, bank, receivable, inventory, VAT input -> `CURRENT_ASSET`; fixed assets, accumulated depreciation -> `NON_CURRENT_ASSET`; payable, GRNI, VAT output -> `CURRENT_LIABILITY`; shareholder loan -> `NON_CURRENT_LIABILITY`; equity roles -> `EQUITY`; sales revenue -> `REVENUE`; inventory gain -> `OTHER_INCOME`; COGS -> `COST_OF_SALES`; inventory loss -> `INVENTORY_ADJUSTMENT`; depreciation -> `DEPRECIATION`). Accounts without a role stay unclassified until the owner sets them.
- **The operating chart**: `StandardChart` gains the expense tree below as *ordinary accounts* (no posting role - the user chooses them on a voucher), created for every new organization and installable on an existing one by an explicit, idempotent action `POST /accounts/install-standard-operating-accounts` (never silently imposed on an owner's own chart):

| Code | Account | Behaviour |
|---|---|---|
| 6000 | Operating Expenses (heading) | |
| 6100 | Staff Costs (heading): 6110 Salaries and Wages | FIXED |
| | 6120 Overtime and Allowances · 6130 Staff Welfare | VARIABLE · MIXED |
| 6200 | Occupancy (heading): 6210 Rent · 6240 Security and Cleaning | FIXED |
| | 6220 Electricity and Utilities · 6230 Repairs and Maintenance | MIXED |
| 6300 | Selling and Distribution (heading): 6310 Transport and Fuel · 6320 Packaging Materials · 6340 Commission | VARIABLE |
| | 6330 Delivery Vehicle Running · 6350 Marketing and Promotion | MIXED |
| 6400 | Administration (heading): 6410 Telephone and Internet · 6430 Professional Fees · 6440 Licences and Fees · 6450 Insurance | FIXED |
| | 6420 Office Supplies · 6460 Bank and Mobile-Banking Charges · 6490 Miscellaneous | VARIABLE |
| | 6470 Cash Over / Short (role `CASH_OVER_SHORT`, used by F7) | VARIABLE |
| 7000 | Finance and Tax (heading): 7100 Interest Expense (`FINANCE_COST`, FIXED) · 7200 Income Tax Expense (`INCOME_TAX`) | |

- New role `CASH_OVER_SHORT` (the `account_role_valid` CHECK widened, `AccountRole` and `StandardChart` kept in lockstep, which `StandardChartTest` already enforces).
- `AccountView` / create / update carry `statementSection` and `costBehavior`; the chart screen can edit them; a **data-quality metric** (plan 40 DQ-010) counts unclassified expense accounts.

### F1 - Settlement accounts (several cash, bank and wallet accounts) - **absorbed into plan 43 X1 (account determination)**

*Kept below as the requirement; the build happens as settlement rules in plan 43 X1.*

```sql
CREATE TABLE accounting.settlement_account (
    id uuid PRIMARY KEY DEFAULT uuidv7(), organization_id uuid NOT NULL,
    method varchar(20) NOT NULL,                       -- CASH | BANK_TRANSFER | MOBILE_BANKING (the existing PaymentMethod vocabulary)
    label varchar(80) NOT NULL,                        -- "Mirpur till", "bKash business", "City Bank current"
    account_id uuid NOT NULL REFERENCES accounting.account (id),
    location_id uuid, org_unit_id uuid,                -- optional: this account serves that place (a till)
    is_default boolean NOT NULL DEFAULT false, status varchar(20) NOT NULL DEFAULT 'ACTIVE',
    created_at ..., updated_at ..., version bigint NOT NULL DEFAULT 0
);
```
- **Resolution** (published `SettlementAccountQuery.resolve(organizationId, method, locationId, requestedId)`): an explicit `settlementAccountId` on the document if given and valid; else the account for `(method, location)`; else for `(method, nearest org unit)`; else the default for `method`; else the existing role fallback (`CASH`, `BANK`). Existing behaviour is the last fallback, so nothing breaks.
- The account must be an active, postable asset leaf. Customer receipts and supplier payments accept an optional `settlementAccountId`; the journal line already records which account was used, so wallet and till balances need no new receipt column.
- Touches `sales` and `purchasing` only at the call that today asks for a role (`requireSettlementAccount`).
- Permission `ACCOUNTING.MANAGE_ACCOUNTS`; endpoints `GET/POST/PUT /settlement-accounts`, archive / activate.

### F2 - The expense voucher (inside `accounting`)

**Where it lives:** in the `accounting` module, by the owner's decision (section 1). It is a new aggregate with its own service, controller and tables, next to the manual journal; it posts through the module's own posting code. No new module and no change to the layer matrix. The expense features arrive as their own files per kind (`internal/domain/ExpenseVoucher`, `internal/service/ExpenseVoucherService`, `internal/web/ExpenseVoucherController` ...), so the module grows by files, not by tangling; if it ever becomes too large it can be split along the same seams.

```sql
CREATE TABLE accounting.expense_voucher (
    id uuid PRIMARY KEY DEFAULT uuidv7(), organization_id uuid NOT NULL,
    voucher_no varchar(30) NOT NULL,                   -- EXP-000123, gapless via SequenceService
    location_id uuid, org_unit_id uuid,                -- stamped (rule 19); NULL = organization-level (head-office) expense
    occurred_at timestamptz NOT NULL,                  -- when the money was spent (rule 9)
    payee varchar(200) NOT NULL, payee_reference varchar(100),   -- free text: accounting may not read the `supplier` module (layer matrix)
    payment_method varchar(20) NOT NULL, settlement_account_id uuid NOT NULL,
    reference varchar(100), memo varchar(500),
    total_amount numeric(19,4) NOT NULL,
    status varchar(20) NOT NULL,                       -- PENDING_APPROVAL | POSTED | REVERSED   (approval only if the organization sets a threshold)
    journal_entry_id uuid, reversal_of_id uuid,
    created_at ..., created_by ..., updated_at ..., updated_by ..., version bigint NOT NULL DEFAULT 0,
    CONSTRAINT expense_voucher_no_unique UNIQUE (organization_id, voucher_no)
);
CREATE TABLE accounting.expense_voucher_line (
    id uuid PRIMARY KEY DEFAULT uuidv7(), voucher_id uuid NOT NULL REFERENCES accounting.expense_voucher (id),
    line_no smallint NOT NULL, account_id uuid NOT NULL,       -- an EXPENSE-type account chosen on the voucher
    amount numeric(19,4) NOT NULL, description varchar(300),
    CONSTRAINT expense_line_amount_positive CHECK (amount > 0), CONSTRAINT expense_line_no_unique UNIQUE (voucher_id, line_no)
);
```
- **Aggregate** `ExpenseVoucher` (the *payment voucher* - money paid out that is not a supplier payment for goods): `record(...)` validates at least one line, positive amounts, `total = Σ lines`, every line on an allowed account (next bullet), **one purpose per voucher**, the settlement account is usable, the business date passes `BusinessDates`; `post()` -> journal; `reverse()` once. Rich aggregate, rule 17.
- **What a payment voucher may pay (found by the shareholder-funding scenario, 2026-10-21).** A business pays for more than expenses, so the debit accounts are classified into four *purposes*, derived from the account (the voucher shows its purpose, and reports and approvals use it): **`EXPENSE`** - an operating expense account (salaries, rent, utilities, fuel, packaging, repairs ...; also `CASH_OVER_SHORT`); **`ASSET`** - a non-control asset account (equipment and vehicles under `FIXED_ASSETS`, prepaid expenses, deposits paid); **`LOAN_REPAYMENT`** - `SHAREHOLDER_LOAN` or another non-control liability; **`OWNER_PAYMENT`** - `DRAWINGS` (owner withdrawals, dividends). **Never allowed:** the receivable, payable, goods-received-not-invoiced, VAT, inventory, cost-of-goods-sold and inventory-loss accounts - only their own flows (sales, purchasing, inventory) may touch them - and bank / cash accounts as a debit (that is a transfer, F7). Mixed purposes in one voucher are refused (`EXPENSE_MIXED_PURPOSE`), so a salary and a shareholder withdrawal can never hide in one document.
- **Sensitive purposes.** `ASSET`, `LOAN_REPAYMENT` and `OWNER_PAYMENT` vouchers - and any other receipt voucher that credits equity or a liability - need the separate permission **`ACCOUNTING.CAPITAL_RECORD`** (a clerk who records fuel cannot record a shareholder withdrawal) and, by default, an approval (`accounting.voucher.sensitive_requires_approval`, a setting, default on).
- **Fixed assets and depreciation.** An equipment purchase is an `ASSET` voucher (not an expense). Until a fixed-asset register exists (section 9), the monthly depreciation is a **recurring journal** (F3): Dr depreciation expense / Cr accumulated depreciation.
- **Posting (one transaction, rule 6):** Dr each expense account (stamped with the voucher's location and org unit) / Cr the settlement account; `source_doc_type = EXPENSE`; reversal is the ledger's reversal of that entry (`SourceDocType.EXPENSE` added to the document-owned list so a generic reversal is refused, as for every other document).
- **Location capability (rule 18):** a new capability `SPEND` ("this place can incur expenses"), checked in the application service; an organization-level voucher (no location) needs organization scope. Defaults: enabled on existing location types so nothing is blocked on day one.
- **Optional approval** (a configurable step, not a workflow engine): if the organization sets an expense approval threshold (a small `accounting.accounting_setting` row), a voucher at or above it is created `PENDING_APPROVAL` and posts on `approve`; default off.
- **Permissions** (added to the existing `ACCOUNTING.*` family): `ACCOUNTING.EXPENSE_READ`, `ACCOUNTING.EXPENSE_RECORD` (scope: the location, so a branch can record its own), `ACCOUNTING.EXPENSE_REVERSE`, `ACCOUNTING.EXPENSE_APPROVE`, `ACCOUNTING.EXPENSE_TEMPLATE_MANAGE`, and `ACCOUNTING.CAPITAL_RECORD` (equity, loan and fixed-asset movements).
- **Endpoints:** `POST /expense-vouchers` (`Idempotency-Key` required), `GET /expense-vouchers` (filters `locationId`, `orgUnitId`, `accountId`, `from`, `to`, `payee`, `q`; keyset paging; place reach as in `SalesListPlaces`), `GET /expense-vouchers/{id}`, `POST /expense-vouchers/{id}/reverse`, `POST /expense-vouchers/{id}/approve`.
- **Error codes** (added to the accounting error enum): `ACCOUNTING.EXPENSE_VOUCHER_NOT_FOUND` · `EXPENSE_ACCOUNT_NOT_ALLOWED` · `EXPENSE_MIXED_PURPOSE` · `EXPENSE_SETTLEMENT_ACCOUNT_INVALID` · `EXPENSE_EMPTY` · `EXPENSE_AMOUNT_MISMATCH` · `EXPENSE_ALREADY_REVERSED` · `EXPENSE_LOCATION_CANNOT_SPEND` · `EXPENSE_APPROVAL_REQUIRED` · `EXPENSE_NOT_PENDING`.
- **Daily expenses** (the owner's phrase) is then simply this table grouped by day, place and account - an analytics query over a pack that reconciles to the ledger.

#### F2b - The other receipt voucher (money in that is not from a sale)

The mirror of the expense voucher, built in the same slice with the same fields and rules, opposite side: **Dr** the settlement account (cash, bank, wallet) / **Cr** an account chosen on the voucher. It exists so that *every* movement of money has a proper document and none needs a hand-written journal: the owner putting in capital, a loan received, bank interest, scrap or other income, a refund received.
- Allowed credit accounts: type `INCOME` (other than the sales-revenue role - sales revenue comes only from sales invoices, so this cannot be used to bypass them), `EQUITY` (capital, premium), or `LIABILITY` (shareholder loan, other loans) - never the receivable, payable, goods-received-not-invoiced, VAT or inventory control accounts, which only their own flows may touch.
- Stamped with location and org unit like every document; `RV-` gapless number; `source_doc_type = OTHER_RECEIPT`; reversible once; `Idempotency-Key` required.
- Permissions `ACCOUNTING.RECEIPT_RECORD` and `ACCOUNTING.RECEIPT_REVERSE`; error codes `ACCOUNTING.RECEIPT_VOUCHER_NOT_FOUND`, `RECEIPT_ACCOUNT_NOT_ALLOWED`, `RECEIPT_ALREADY_REVERSED`.
- **Shareholder funding example.** Shareholders cover a loss by adding 500 000: an other receipt voucher, credit `SHARE_CAPITAL` (new capital) or `SHAREHOLDER_LOAN` (to be repaid) - tagged with the **related party** (the shareholder) so the equity roll-forward and the personal statement per shareholder come for free (F2c; FN-028, FN-037). Cash rises, **profit is untouched**, equity rises (capital) or liabilities rise (loan); the loss stays visible in the income statement. The money is then spent through supplier payments (purchasing), payment vouchers (salaries, rent, equipment, loan repayment) and the ordinary sales and purchase flows. Share ownership percentages and certificates are legal records the system does not keep.
- Customer deposits and supplier advances are *not* this voucher: they sit against a party and must later be applied to an invoice, which is the separate decision listed in section 9.

### F2c - Related parties and shareholder current accounts (capital, loans, advances, drawings, set-off)

**The need (owner, 2026-10-21).** Shareholders put money in: some as **capital** that every shareholder must pay and that stays; some as **money they will withdraw** ("I gave 10 000, I will take it back"). Shareholders - and sometimes staff or other people - also **borrow from the business** and repay later in cash or by **adjusting against what the business owes them**. This needs a proper, per-person record, not shared accounts and notes.

**The model: a person's current account.** A `related_party` is anyone the business has money dealings with outside sales and purchases: a shareholder, a staff member, someone else. Every posting that concerns them carries their id, exactly as customer and supplier postings carry theirs. Four kinds of balance per person, each on its own control account:

| Kind | Control account | Normal side | Meaning |
|---|---|---|---|
| **Capital** | `SHARE_CAPITAL` (existing; share premium for premiums) | credit (equity) | money paid in and kept; reduces nothing |
| **Loan from the person** | `SHAREHOLDER_LOAN` (existing) | credit (liability) | repayable: the business owes them |
| **Advance or loan to the person** | `RELATED_PARTY_RECEIVABLE` (**new role**, "Advances and loans to related parties", current asset) | debit (asset) | repayable: they owe the business |
| **Drawings / dividends** | `DRAWINGS` (existing) | debit (equity) | taken for good; nothing to repay |

Because the control accounts stay single and clean on the balance sheet, a new shareholder needs **no new accounts** - only a `related_party` record. Per-person balances are the control account filtered by the person's id.

**Data**

```sql
CREATE TABLE accounting.related_party (
    id uuid PRIMARY KEY DEFAULT uuidv7(), organization_id uuid NOT NULL,
    kind varchar(20) NOT NULL,                      -- SHAREHOLDER | STAFF | OTHER
    code varchar(30) NOT NULL, name varchar(200) NOT NULL, phone varchar(40), email varchar(200), notes varchar(500),
    ownership_pct numeric(7,4),                     -- informational only (display, the default split of a capital call); not a legal share register
    status varchar(20) NOT NULL DEFAULT 'ACTIVE', created_at ..., updated_at ..., version bigint NOT NULL DEFAULT 0,
    CONSTRAINT related_party_code_unique UNIQUE (organization_id, code)
);
ALTER TABLE accounting.journal_line ADD COLUMN related_party_id uuid;      -- additive; nullable; set at insert only
-- replace journal_line_one_partner: at most one of customer_id, supplier_id, related_party_id
CREATE INDEX journal_line_related_party_idx ON accounting.journal_line (related_party_id, account_id, occurred_at) WHERE related_party_id IS NOT NULL;
CREATE TABLE accounting.capital_call (id, organization_id, call_no, name, called_on, due_on, basis /* EQUAL|BY_OWNERSHIP|CUSTOM */, total_amount, status /* OPEN|CLOSED|CANCELLED */, ...);
CREATE TABLE accounting.capital_call_line (id, capital_call_id, related_party_id, amount_due, UNIQUE (capital_call_id, related_party_id));
CREATE TABLE accounting.related_party_settlement (id, organization_id, settlement_no, related_party_id,
    kind /* SET_OFF | CONVERT_TO_DRAWINGS */, amount, occurred_at, memo, status /* PENDING_APPROVAL|POSTED|REVERSED */, journal_entry_id, reversal_of_id, ...);
```

**The documents (all in accounting; all sensitive, so `ACCOUNTING.CAPITAL_RECORD` and, by default, approval)**

- **Money in from the person** = an *other receipt voucher* (F2b) with a **related party** and a purpose: `CAPITAL_IN` (Cr `SHARE_CAPITAL`), `LOAN_IN` (Cr `SHAREHOLDER_LOAN`), `ADVANCE_REPAYMENT_IN` (Cr `RELATED_PARTY_RECEIVABLE`). Dr the cash, bank or wallet account.
- **Money out to the person** = a *payment voucher* (F2) with a related party and a purpose: `LOAN_REPAYMENT_OUT` (Dr `SHAREHOLDER_LOAN`), `ADVANCE_OUT` (Dr `RELATED_PARTY_RECEIVABLE`), `DRAWINGS_OUT` (Dr `DRAWINGS`). A voucher for a related-party purpose without a related party is refused (`ACCOUNTING.RELATED_PARTY_REQUIRED`).
- **Split by purpose, same person (owner's case, 2026-10-21).** One receipt from a person may be split across *that person's* purposes: founder A brings 10 000, of which 4 000 repays his earlier advance (`ADVANCE_REPAYMENT_IN`) and 6 000 is new capital (`CAPITAL_IN`) - one document, one entry (Dr cash 10 000 / Cr advance 4 000 / Cr capital 6 000). The same applies to a payment to one person (part loan repayment, part drawings). A repayment part may not exceed the person's open advance (`SETTLEMENT_EXCEEDS_BALANCE`), and every part must name the same related party (`SETTLEMENT_PARTY_MISMATCH`). This is the one exception to "one purpose per voucher", allowed because every part concerns one person's own current account.
- **Recovery line (salary deduction and the like).** A payment voucher may carry **recovery lines** that credit the person's `RELATED_PARTY_RECEIVABLE`: salary 30 000 as an expense line, a recovery of 10 000 of his advance, 20 000 paid in cash - one document, one entry, his advance reduced.
- **Set-off (adjustment without cash).** `POST /related-party-settlements` `SET_OFF`: Dr `SHAREHOLDER_LOAN` / Cr `RELATED_PARTY_RECEIVABLE` for the same person - what the business owes him is netted against what he owes it. Refused if the amount exceeds either open balance (`SETTLEMENT_EXCEEDS_BALANCE`) or the two sides are not the same person. `CONVERT_TO_DRAWINGS` turns an advance he will not repay into drawings (Dr `DRAWINGS` / Cr `RELATED_PARTY_RECEIVABLE`); always needs approval.
- **Capital calls (the "all shareholders must pay, some pay later" case).** A call states a total, a due date and the split (equal, by ownership %, or custom per person). It is **a memorandum**: by default **nothing is posted when the call is made**, so promises never inflate the books; each `CAPITAL_IN` receipt can name the call line it pays, and the call shows paid, outstanding and overdue per shareholder. (An accountant who wants called-up capital booked as a receivable can switch that on later; decision D-F18.)
- **Reversal** of any of these is the usual single reversal; reversing a settlement restores both balances.

**Reads**
- `GET /related-parties/{id}/statement?from&to` (or `asOf`) - opening, every movement by kind with its document, closing, and the **net position** ("the business owes him 30 000" / "he owes the business 12 000"), using the same date modes as every other report.
- `GET /related-parties/summary?asOf` - per person: capital paid, capital calls outstanding, loan owed to him, advances owed by him, drawings in the year, net. Equity roll-forward per shareholder (FN-037).
- **Control (new, DQ-016):** Σ of every person's balance on a control account equals that account's ledger balance; a posting to a related-party control account without a person is refused at write time and reported if it ever appears (a manual journal).

**Permissions and rules.** `ACCOUNTING.RELATED_PARTY_MANAGE` (create / edit the people), `ACCOUNTING.CAPITAL_RECORD` (record any of the above), `ACCOUNTING.CAPITAL_READ` (see the statements - not every accountant should read what each shareholder owes). Out of scope for now: interest on loans, repayment instalment schedules, a legal share register with certificates and ownership transfers (the ownership % is for display and for the default split only). Whether the law or the company's articles restrict loans to shareholders or directors is the owner's accountant's question; the approval default is there to put a second person on every such movement.

**Error codes:** `ACCOUNTING.RELATED_PARTY_NOT_FOUND` · `RELATED_PARTY_REQUIRED` · `RELATED_PARTY_ARCHIVED` · `SETTLEMENT_EXCEEDS_BALANCE` · `SETTLEMENT_PARTY_MISMATCH` · `CAPITAL_CALL_NOT_FOUND` · `CAPITAL_CALL_LINE_OVERPAID` · `CAPITAL_CALL_CLOSED`.

**Tests:** a person's statement equals the control accounts filtered by the person; Σ persons = control account (DQ-016); capital call outstanding = due - received; set-off keeps both balances non-negative and the trial balance zero; convert-to-drawings needs approval; recovery line reduces the advance by exactly its amount; the sensitive permission and the approval default; reversal restores balances; the new column is null for every old row (migration test); idempotency on every new document.

### F3 - Recurring costs (fixed-cost commitments)

- `accounting.expense_template`: name, payee, account lines, default amount, frequency (`MONTHLY` day-of-month, `WEEKLY` weekday, `YEARLY` month and day), `starts_on`, `ends_on`, place, default settlement account, `auto_post` (default false), status.
- `accounting.expense_due`: one row per template and due date, unique `(template_id, due_on)`, status `DUE` / `POSTED` / `SKIPPED`, `voucher_id`. A scheduled job (`internal/job`, like the existing sweepers) generates dues for the coming weeks **idempotently**.
- The owner sees *"Rent, 5th, 120 000 - confirm paid"*, adjusts the amount (electricity varies) and posts in one step; an `auto_post` template posts itself. **Committed fixed cost per month** = Σ active templates normalised to a month - an input to analytics FN-005, break-even (PF-019) and the cash forecast (AN-014).
- **Recurring journals** (month-end accruals and prepayment releases, the other half of a month-end routine): `accounting.recurring_journal` is a template of fixed lines (accounts, debit / credit, place), a schedule (monthly on a day or on the last day) and a mode - `DRAFT_FOR_REVIEW` (default: the accountant sees it in the month-end checklist and posts it) or `AUTO_POST`. Generated idempotently like dues, posted through the normal `PostingService` (so the period lock and the back-date window apply).
- Permissions `ACCOUNTING.EXPENSE_TEMPLATE_MANAGE` / `ACCOUNTING.EXPENSE_RECORD`; recurring journals use `ACCOUNTING.POST`.

### F4 - Statements, general ledger and place views (`accounting`)

A published `StatementQuery` (read-only, `api/query`) and endpoints under `/ledger`:

| Statement | Content | Notes |
|---|---|---|
| `GET /ledger/income-statement?organizationId&from&to&locationId&orgUnitId&compare` | Revenue; cost of goods sold; **gross profit**; stock gains and losses; **operating expenses by group** (the account tree, subtotals) and by cost behaviour; **operating profit**; depreciation; finance costs; profit before tax; tax; **net profit** | Accrual basis; closing entries excluded; entries with no place appear as *Unallocated* so places + unallocated = total; comparatives for a prior period |
| `GET /ledger/balance-sheet?organizationId&asOf` | Current and non-current assets, current and non-current liabilities, equity including **current-year earnings computed from the open year** (virtual closing until F8 posts a real one) | Check `assets = liabilities + equity` is part of the result; by-place view is partial and says so (equity is not a place figure) |
| `GET /ledger/cash-flow?organizationId&from&to` | **Direct method**: opening cash and bank; receipts from customers; other receipts; payments to suppliers; expenses by group; owner movements; closing | Cash = all `CASH` / `BANK` roles and all settlement accounts; grouped by `source_doc_type`; reconciles to the balance sheet's cash |
| `GET /ledger/accounts/{id}/activity?from&to&locationId&orgUnitId` | General-ledger report: lines with running balance | Drill target of every statement line |
| `GET /ledger/trial-balance` (extended) | By period and by place | Existing endpoint stays |
| `GET /ledger/cash-book?organizationId&accountId&locationId&date` | The classic **daily cash book**: opening, receipts by kind, payments by kind, closing, per cash account and place | Reads the same lines; the form many small businesses already use |

- **Date selection (all statements and the cash book).** Each endpoint takes exactly one *date selection*: `from` + `to` (a range, both inclusive, in the organization's time zone) **or** `asOf` (the position at the end of that day) **or** `fiscalYearId` + `quarter` (1-4) or `periodNo` (1-12) **or** `preset` (`THIS_MONTH`, `LAST_QUARTER`, `THIS_FISCAL_YEAR`, `LAST_7_DAYS` ...); a daily report takes `date`. Comparison: `compare=PREVIOUS_PERIOD | SAME_PERIOD_LAST_YEAR | CUSTOM` with `compareFrom` / `compareTo`. Invalid combinations answer `ACCOUNTING.INVALID_DATE_SELECTION`; a `from` after the `to`, a date before the first fiscal year or a range wider than the limit is refused with the reason. `GET /ledger/date-presets?organizationId` returns the labelled choices (including the real fiscal periods, "Oct 2026", "Q2 FY2026-27") and the earliest and latest selectable dates, so the screen builds the right picker for each report. Plan 40 defines the same date modes for analytics reports; both use one resolver.
- Permission `ACCOUNTING.READ` at organization scope (these are the *books*); the place-scoped, role-friendly views are analytics', so a branch manager sees their branch's figures there without being granted the whole ledger.
- Tests: the statement totals equal the trial balance (test 3 extended); `assets = liabilities + equity` after a full cycle (test 9 extended with an expense); a closed-period and a reversed-entry case; place sums + unallocated = total.

### F4b - Statement layouts (customisable statements)

A statement's *shape* is data. `accounting.statement_layout` (kind `INCOME` / `BALANCE` / `CASHFLOW` / `CUSTOM`, name, `is_system`, status) and `accounting.statement_layout_line` (`line_no`, `code`, `label`, `line_type` `HEADING` / `ACCOUNTS` / `SUBTOTAL` / `FORMULA` / `SPACER`, `selector`, `sign`, `formula`, `indent`, `bold`, `show_zero`, `show_pct_of`).

- A line's **selector** picks accounts by any mix of: explicit accounts, a code range (`6100-6199`), a tree node and its descendants, a `statement_section`, a `cost_behavior`, or a posting role. A **formula** line combines other lines by code with the same safe grammar as analytics derived metrics (`L10 + L20 - L30`, `safe_div`), so a subtotal, a contribution margin or a percentage row is one line, not code.
- **System layouts** ship read-only: the standard income statement, the standard balance sheet, the direct cash flow, and a **management P&L** (revenue - variable costs = contribution; - fixed costs = operating profit). The owner **clones** a layout and edits it - rename lines, regroup expenses, add subtotals, hide zero rows - and sets the default per statement in settings (`accounting.statements.default_layout.*`). Every statement endpoint and close pack takes `layout=<id>`.
- **Nothing can silently disappear:** after the selectors are applied, any account with a balance that no line claims appears in an automatic *"Unmapped accounts"* row, so a layout's total always equals the trial balance, and the layout editor warns before saving.
- Permission `ACCOUNTING.MANAGE_ACCOUNTS` (the existing chart-management permission); a feature switch `accounting.statement_layouts` exists so an owner who wants only the standard statements sees nothing extra.

### F5 - Open items, aging and due dates - **mostly absorbed into plan 43 X0 / X3**

*Plan 43 puts the due date on the receivable / payable **line** (instalments) and builds the open-item engine (bill-wise allocation, advances, unapply). What remains here: the aging endpoints and the account statements reading it. The entry-level `due_on` column below is superseded.*

- Additive: `ALTER TABLE accounting.journal_entry ADD COLUMN due_on date;` (nullable; set at insert only, so the append-only trigger is untouched). `JournalCommand` gains an optional `dueOn`. Sales sets it on the AR posting (invoice date + the customer's terms, stamped onto the invoice as `payment_terms_days` - plan 40 R1-1); purchasing sets it from the supplier invoice's `due_date` or the supplier's terms. An entry without a due date is treated as due on its own date and flagged.
- Published `OpenItemQuery` (`api/query`): `openReceivables(organizationId, asOf, customerId?, placeFilter?)` and `openPayables(...)` -> per document: number, party, date, due date, amount, allocated, **outstanding**, days past due. Source: the AR / AP control lines tagged with the party, less `payment_allocation` rows up to `asOf` (the traceability the ledger already keeps).
- Endpoints `GET /ledger/open-receivables`, `GET /ledger/open-payables` with an aging summary (current, 1-30, 31-60, 61-90, 90+). Analytics' `AGING` analyzer, DSO, DPO, expected collections and the customer payment-behaviour KPIs read these.
- Answers the standing `BACKLOG.md` item ("what is still unpaid?").

### F6 - Budgets - **DEFERRED to the backlog (owner, 2026-10-21)**; the design below is kept for when it is picked up

```sql
CREATE TABLE accounting.budget (id, organization_id, fiscal_year_id, name, version_no int, status /* DRAFT|APPROVED|SUPERSEDED */, approved_at, approved_by, notes, ... );
CREATE TABLE accounting.budget_line (id, budget_id, account_id, period_no smallint, location_id, org_unit_id, amount numeric(19,4),
    CONSTRAINT budget_line_unique UNIQUE NULLS NOT DISTINCT (budget_id, account_id, period_no, location_id, org_unit_id));
```
- Create a budget for a fiscal year; fill by import (CSV), by copying last year's actuals times a factor, by spreading evenly or by a seasonal profile; **approve** freezes it (an approved budget is immutable; a change is a new version that supersedes it - the same append-only spirit as the ledger); only one approved version per year is *current*.
- Revenue and expense lines, optionally per place. Published `BudgetQuery`. Variance and attainment are analytics (FN-032, FN-033, BU-004).
- Permissions `ACCOUNTING.BUDGET_MANAGE`; reads under `ACCOUNTING.READ`. Endpoints `POST /budgets`, `PUT /budgets/{id}/lines`, `POST /budgets/{id}/approve`, `GET /budgets`.
- Distinct from analytics *targets* (operational numbers on a metric); a budget is an account-based financial plan.

### F7 - Cash sessions (till reconciliation) and cash transfers

- `accounting.cash_session`: location, settlement account (the till), opened by / at, opening cash, **expected cash** (opening + cash receipts at the location - cash paid out in the window, read from the ledger lines of that account and place), `counted_cash` entered at close, variance, status `OPEN` / `CLOSED`. Closing posts the variance Dr / Cr `CASH_OVER_SHORT` against the till account, stamped to the place. One open session per till.
- `accounting.cash_transfer`: move money between two settlement accounts (till -> safe, cash -> bank deposit, bank -> bKash top-up) with both ends stamped; posts Dr destination / Cr source. Replaces the manual journal the owner would otherwise write.
- Gives the cash-over/short KPI (FN-040), branch cash position (BR-006) and a clean deposit trail.

### F8 - Close management: month-end, quarter-end, year-end

**The idea.** Closing is not a button that flips a flag; it is a small, recorded business process: *run the checks, fix what they find, review, sign off, freeze the evidence, lock the books* - at three levels with one mechanism. Today's per-month flag stays as the lock; everything around it is new.

**Three levels, one mechanism**

| Level | Covers | Prerequisite | What it adds |
|---|---|---|---|
| **MONTH** | one fiscal period | previous month closed (setting `accounting.close.enforce_order`, default on) | the lock on posting (existing), a checklist, a frozen **month pack** |
| **QUARTER** | three consecutive periods: P1-3, P4-6, P7-9, P10-12 of the fiscal year | its three months closed (the run can close the missing ones in one guided pass if nothing blocks) | quarter checks, a frozen **quarter pack**, and a seal: no month inside it can be reopened until the quarter is |
| **YEAR** | all twelve periods | all months closed, and all four quarters if `accounting.close.quarter_required` | the **closing entry**, the year **pack**, the year marked closed, optionally the next year created |

Quarter close is optional by policy (default off): a business that reports quarterly turns it on; one that does not never sees it. A fiscal year remains exactly twelve monthly periods; a quarter is a *grouping*, not a new calendar (decision D-F10).

**The checklist is modular: `CloseCheck`, an inverted contract (`platform/api/close`)**

```java
public interface CloseCheck {
    String key();                         // "sales.no_stale_drafts"
    String label();  String help();
    Set<CloseLevel> levels();             // MONTH | QUARTER | YEAR
    boolean manual();                     // true = an attestation the user ticks ("accruals reviewed")
    CloseCheckResult run(CloseContext c); // organization, [from, to) range, level  ->  PASS | WARN | FAIL, a count, detail, a drill reference
}
```

The owning module implements its own checks in `internal/close/` (a new package kind, the same inverted shape as analytics packs and `ScopeHierarchy`), because `accounting` may not read their tables - which is also why the old *"Phase 4 must add"* comment never got done. Accounting collects every `CloseCheck` bean. Initial checks:

| Check | Module | Default severity |
|---|---|---|
| Trial balance sums to zero | accounting | BLOCKER |
| Receivable control = Σ customer balances; payable control = Σ supplier balances | accounting | BLOCKER |
| Previous period closed; no entry dated in the period is unposted | accounting | BLOCKER |
| Recurring dues and recurring journals of the period resolved (posted or skipped) | accounting | BLOCKER |
| Expense vouchers awaiting approval = 0; till sessions all closed | accounting | BLOCKER |
| No draft / pending sales or purchasing documents dated in the period | sales, purchasing | BLOCKER (the missing guard) |
| Stock value = inventory account (control #10); stock balances = movements (control #2) | inventory | BLOCKER |
| Deliveries not yet invoiced; goods received not invoiced | sales, purchasing | WARNING |
| Stock count done in the period for each location; expired stock still on hand; transfers in transit beyond n days | inventory | WARNING |
| **Owner-defined attestations** ("accruals reviewed", "bank reconciled", "budget variance reviewed"), each with a text and a required role | settings | ATTESTATION |

**The owner customises the policy** (settings, plan 42): every check is set to `BLOCKER`, `WARNING` or `OFF` (`accounting.close.check.<key>`); a BLOCKER can never be waived, a WARNING can be acknowledged with a note; grace days, order enforcement, reopen policy, second approver, and the contents of each pack are all settings. New modules add checks without touching accounting.

**The month-end flow (guided)**

1. *Start*: `POST /close/runs` creates a run for the level and period range and executes every enabled check; the policy in force is copied into the run (a later settings change never alters a close already made).
2. *Fix*: each failing check carries a drill reference to the documents; the month-end screen lists the recurring dues and journals to post, the accruals to review.
3. *Re-check* as often as needed; **attest** the manual items; **acknowledge** warnings with a note.
4. *Approve* (only if `accounting.close.require_second_approver` is on: a different person with `ACCOUNTING.CLOSE_APPROVE`; maker-checker).
5. *Complete*: the checks run once more inside the closing transaction (so the sign-off never rests on a stale result), the period lock is taken (the same lock posting uses, so a posting racing the close either lands before it or is rejected after), the period is marked closed, the **pack is frozen**, and the close is recorded and audited.

**The close pack (frozen evidence).** At completion the report keys configured for that level (`accounting.close.pack.month|quarter|year`, defaults: trial balance, income statement, balance sheet, cash flow, expense summary, receivables and payables aging, stock valuation and expiry, budget against actual, KPI scorecard) are run for the closed range and stored write-once as `close_snapshot` rows (`platform.forbid_mutation`). Opening a closed period's statement returns the frozen version labelled *"as closed on 2026-11-04 by X"*, with a *"differs from live"* flag if anything moved after a reopen. This is the answer to "what did we report?".

**Year-end specifics.** Complete a year close and the process posts **one closing entry** (`source_doc_type = YEAR_END_CLOSE`) that zeroes every income and expense account against `RETAINED_EARNINGS`, inside period 12 before it is sealed; closing entries are excluded from every P&L metric and comparison. Balance-sheet accounts need no carry-forward (the ledger is cumulative). If no fiscal year covers the day after, the run offers to create it (`accounting.close.auto_create_next_year`), because posting would otherwise fail on 1 January. Until the year is closed the balance sheet computes current-year earnings virtually (F4), so closing is a *freeze*, not a prerequisite for correct statements.

**Reopening.** `ACCOUNTING.REOPEN_PERIOD`, a **reason is mandatory**, audited, recorded in the append-only `close_event`. The hierarchy is respected top-down: a month inside a closed quarter or year cannot be reopened until the quarter / year is; reopening a year **reverses the closing entry** with a new entry. By default (`reopen_policy = LATEST_ONLY`) only the most recently closed period can be reopened; the alternative `ANY_WITH_STALE_FLAG` lets an earlier one be reopened and marks every later closed period `STALE` (its balance-sheet snapshot no longer matches) until it is re-closed. Re-closing produces a new pack version; earlier versions stay as history.

**Data (sketch; frozen at the slice's approval)**

```sql
accounting.close_run (id, organization_id, level, fiscal_year_id, from_period_no, to_period_no,
    status /* IN_PROGRESS | AWAITING_APPROVAL | CLOSED | REOPENED | ABANDONED */,
    prepared_by, approved_by, started_at, closed_at, policy jsonb, note, version);
accounting.close_check_result (id, close_run_id, check_key, severity, outcome /* PASS|WARN|FAIL|ATTESTED|ACKNOWLEDGED */, count, detail jsonb, actor, noted_at, note);
accounting.close_snapshot (id, close_run_id, report_key, layout_id, payload jsonb, produced_at);   -- append-only
accounting.close_event (id, organization_id, level, fiscal_year_id, from_period_no, to_period_no,
    action /* CLOSED | REOPENED */, actor, reason, occurred_at, close_run_id);                     -- append-only
-- plus: one non-abandoned run per (organization, level, fiscal year, range); fiscal_period.status stays the lock's source of truth
```

**API** (`/close`): `GET /close/status?organizationId&fiscalYearId` (the grid of 12 periods, 4 quarters and the year with state, due date = period end + grace days, days overdue, blocker count) · `POST /close/runs` (`Idempotency-Key`) · `GET /close/runs/{id}` · `POST /close/runs/{id}/recheck` · `POST .../checks/{key}/attest` · `POST .../checks/{key}/acknowledge` · `POST .../approve` · `POST .../complete` · `POST .../reopen` `{reason}` · `POST .../abandon` · `GET .../pack` and `.../pack/{reportKey}` · `GET /close/checks` (the catalogue with the effective policy). The existing `POST /fiscal-periods/{id}/close` and `/reopen` keep working as thin shortcuts over the same service under the organization's policy (a contract note for the frontend).

**Permissions** (organization scope): `ACCOUNTING.CLOSE_PERIOD` (month, existing), `ACCOUNTING.CLOSE_QUARTER`, `ACCOUNTING.CLOSE_YEAR`, `ACCOUNTING.REOPEN_PERIOD`, `ACCOUNTING.CLOSE_APPROVE`.

**Error codes:** `ACCOUNTING.CLOSE_BLOCKED` (details list the failing checks) · `CLOSE_OUT_OF_ORDER` · `CLOSE_PERIODS_NOT_CLOSED` · `CLOSE_RUN_NOT_FOUND` · `CLOSE_ALREADY_IN_PROGRESS` · `CLOSE_ATTESTATION_REQUIRED` · `CLOSE_NOT_WAIVABLE` · `CLOSE_APPROVER_MUST_DIFFER` · `REOPEN_REASON_REQUIRED` · `REOPEN_BLOCKED_BY_HIGHER_CLOSE` · `REOPEN_NOT_LATEST` · `INVALID_DATE_SELECTION`.

**What close does not do:** it posts nothing at month or quarter level (the ledger is cumulative and P&L accounts roll within the fiscal year); it never locks reading; it never edits a document.

**Tests specific to close:** order enforcement; quarter needs its months; year closing entry zeroes the P&L and leaves `assets = liabilities + equity` intact; closing entries excluded from the P&L; reopen reverses the closing entry; top-down reopen and `LATEST_ONLY`; stale flags under the alternative policy; maker-checker (the approver must differ); a BLOCKER cannot be waived, a WARNING needs a note; snapshot rows are immutable at the database; a settings change does not alter a closed run's policy; **posting racing a close** (either lands before or is rejected - test 8 under concurrency); two accountants starting the same run; idempotent start; each module's checks tested with raw-SQL fixtures; the TODO in `closePeriod` is gone and a draft sales document dated in the period now blocks the close.

---

## 5. What analytics gets from this plan (the dependency map)

| Plan 40 slice / KPI family | Needs |
|---|---|
| S2 overview tiles (cash, receivables, payables) | F1 for wallets / tills (works without it on the single cash and bank roles) |
| S5 payables aging | existing supplier-invoice due dates; F5 for the unified view |
| S6 expenses, fixed / variable, net profit, break-even, runway | **F0, F2, F4**, F3 for committed fixed cost |
| S6 statements, profit bridge | **F4** |
| S6 budget vs actual | **F6 - deferred** (backlog) |
| FN-026 / FN-027 / CU-022 receivables aging, collections | **F5** (+ plan 40 R1-1) |
| BR-006 / FN-040 branch cash, till variance | F1, F7 |
| FN-028, FN-037, FN-047..050, DQ-016 shareholder funding, loans, advances, net position | **F2b, F2c** |
| FN-038, FN-044..046, DQ-013, close status tiles, RP-X01..X04 close packs | **F8** (and plan 42 for the policy) |
| Custom P&L layouts, management P&L | **F4b** |

## 6. Slices (one at a time, each ends with a stop)

| Slice | Content | Est. |
|---|---|---|
| **F0** | Account classification migration + backfill; operating chart; `CASH_OVER_SHORT`; install action; DQ metric | 1.5 d |
| **F2** | Expense voucher **and other receipt voucher** inside `accounting`: aggregates, posting, capability `SPEND`, permissions, endpoints, tests (idempotency, closed period, scope, reversal, trial balance) | 4 d |
| **F2c** | Related parties and shareholder current accounts: `related_party`, the `journal_line.related_party_id` tag and control-account rule, the `RELATED_PARTY_RECEIVABLE` role and default account, party purposes on the two vouchers, recovery lines, set-off and convert-to-drawings, capital calls, statements and summary, DQ-016; tests | 5 d |
| **F4** | `StatementQuery`, income statement, balance sheet, cash flow, GL activity, cash book, place views, **date selection and presets**; tests | 3 d |
| **F4b** | Statement layouts: tables, system layouts, selector + formula evaluator (shared grammar with analytics), unmapped-accounts row, `layout=` on every statement; tests | 2 d |
| **F5** | Aging endpoints and statements over plan 43 X3's open items | 0.5 d |
| **F6** | (deferred to the backlog: budgets) | 0 d |
| **F1** | (absorbed into plan 43 X1) | 0 d |
| **F3** | Recurring costs and recurring journals: templates, dues, generation job, confirm-and-post | 3 d |
| **F7** | Cash sessions and cash transfers | 2 d |
| **F8a** | Close management, month level: `CloseCheck` contract, `close_run` / results / events, the checks of accounting, sales, purchasing and inventory, order rule, audit, reopen with reason, frozen month pack, shortcuts on the old endpoints, tests | 3 d |
| **F8b** | Quarter and year levels: quarter seal, closing entry, year pack, next-year creation, top-down reopen, maker-checker, stale flags | 2.5 d |

About **26-27 working days** (F1 and most of F5 moved to plan 43; F6 budgets deferred). Plan 42 (configuration platform, C0-C2) comes first because the close policy, pack contents and layouts are settings. Recommended order, interleaved with plan 40: **F0, F2, F4** (so net profit and daily expenses are real) alongside analytics S0-S3; **F8a** straight after F4 (it needs the statements for the pack and gives the owner a real month-end); then **F5, F4b** alongside S4-S5; then analytics S6; **F8b, F1, F3, F7** afterwards as the business needs them.

## 7. The ten tests, and what is new

- **#3** (trial balance exactly zero after a full cycle) extended with an expense voucher, a till session and a year-end close (month, quarter and year); **#9** (purchase -> sale end to end) extended with an expense and the three statements; **#8** (posting into a closed period is rejected) applies to vouchers and transfers; **#5** (idempotency) to every new document; **#6** (authorization negative) to vouchers by place and to the statements.
- New: `assets = liabilities + equity`; income statement net profit = change in equity from operations; cash-flow closing cash = balance-sheet cash; place sums + unallocated = total; budget immutability once approved; recurring-due generation is idempotent under concurrent runs; settlement resolution order; every `api/query` method tested with raw-SQL fixtures; statement layouts: every account lands on exactly one line or in the *Unmapped* row and the layout total equals the trial balance; date-selection validation (range, as-of, fiscal, preset) in the organization's zone; plus the close tests listed under F8.

## 8. How the owner verifies by hand (F2 and F4 shown)

1. `POST /expense-vouchers` (with an `Idempotency-Key`): rent, 120 000, paid from cash, location Mirpur. Replay the same key: the stored response comes back, one voucher exists.
2. `GET /ledger/entries?sourceDocType=EXPENSE&sourceDocId=<id>`: Dr 6210 Rent 120 000 (location Mirpur) / Cr Cash 120 000.
3. `GET /ledger/income-statement?from=...&to=...`: Rent appears under Occupancy, operating profit falls by 120 000; filtering `locationId=<Mirpur>` shows it under that branch; the head-office line shows as *Unallocated*.
4. `GET /ledger/balance-sheet`: balanced (`assets = liabilities + equity` is printed); cash is lower by 120 000.
5. `SELECT sum(debit - credit) FROM accounting.journal_line l JOIN accounting.account a ON a.id = l.account_id WHERE a.code = '6210'` equals the statement line.
6. Reverse the voucher: the net effect is zero; the original stays; the reversal is a new entry.
6b. **Shareholders add money:** an other receipt voucher of 500 000 to a shareholder's capital account: cash +500 000, equity +500 000, the income statement unchanged; a clerk without `CAPITAL_RECORD` is refused; with it, the voucher waits for approval (the default). Pay salaries 220 000 (an `EXPENSE` voucher): profit falls by 220 000, equity roll-forward unchanged. Buy a freezer 150 000 (an `ASSET` voucher): cash falls, equipment rises, profit unchanged. Repay 100 000 of loan (`LOAN_REPAYMENT`): cash and loan fall, profit unchanged. A voucher mixing salary and drawings is refused.
7. **Month-end:** `POST /close/runs` for October. Leave a draft sales order dated in October: the run reports a BLOCKER with a link to it. Cancel it, `recheck`, `complete`: October is closed, `POST /journal-entries` dated in October is rejected, `GET /close/runs/{id}/pack` shows the frozen income statement and balance sheet. Try to close December before November: `CLOSE_OUT_OF_ORDER`. `reopen` October without a reason: `REOPEN_REASON_REQUIRED`; with one, it reopens and the event is in `close_event` and the audit log.
8. **Quarter and year:** close the three months of a quarter, run a QUARTER close (a month inside it can no longer be reopened). After all twelve, run the YEAR close: the closing entry appears (`YEAR_END_CLOSE`), every income and expense account reads zero for the year, the balance sheet still balances, and next year exists.
9. **Pickers:** `GET /ledger/income-statement?from=2026-10-05&to=2026-10-20` (a range), `?fiscalYearId=...&quarter=2`, `?preset=LAST_MONTH`, `GET /ledger/balance-sheet?asOf=2026-10-15`, `GET /ledger/cash-book?date=2026-10-20`. Clone the standard income statement as a layout, regroup two expense accounts, and request it with `layout=<id>`: same total, your grouping.

## 9. Not in this plan - bigger decisions that raise analytics accuracy

Recommended order when the owner wants them, each with its own plan: **(1) returns / credit notes and discounts** (revenue and margin are overstated without them; the biggest accuracy gap), **(2) VAT** (already researched, blocked on an accountant), **(3) bad-debt write-off, customer deposits and supplier advances**, **(4) fixed-asset register with depreciation runs**, **(5) payroll / HR** (payroll can be entered as expense vouchers meanwhile), **(6) bank statement import and reconciliation**, **(7) landed cost**, **(8) multi-currency and consolidation**.

## 10. Risks

| Risk | Mitigation |
|---|---|
| Re-classifying accounts changes statements | Classification is metadata used by new reports only; no posting changes; existing accounts keep working unclassified and are flagged. |
| `accounting` grows (66 files today, more with this plan) | Features arrive as separate files per kind, as the guide requires; no new dependency edge, so the boundary test is untouched; the module can still be split along document / ledger seams later. |
| `account_role_unique` blocks several cash accounts | F1 adds settlement accounts and leaves the roles as fallback; no existing posting changes. |
| `due_on` on an append-only table | A nullable column set at insert; `platform.forbid_mutation` is untouched; a migration test proves old rows are unchanged. |
| Owners expect payroll, VAT, bank reconciliation | Section 9 says what is not here and why; vouchers cover payroll cash-out meanwhile. |
| Statement errors are expensive | Statements are tests-first against the trial balance, with the accounting identity asserted on every fixture. |
| Close becomes a bureaucratic wall | Everything is policy: the owner sets each check to BLOCKER / WARNING / OFF, can leave quarter close and the second approver off, and the default blockers are only the integrity checks no accountant would waive. |
| Reopening abused to rewrite history | Mandatory reason, dedicated permission, append-only `close_event`, audit, top-down hierarchy, stale flags, frozen packs keep what was reported. |
| A custom layout hides an account | The automatic *Unmapped accounts* row and the check that a layout's total equals the trial balance. |
| Posting racing a close | The close takes the posting period lock; checks re-run inside the closing transaction; covered by a concurrency test. |
| Settings changed after a close | The policy in force is copied into the run; frozen packs are write-once. |

## 11. Deviations to record on approval

1. **Financial statements, budgets and cost-centre reporting leave the deferred list** (as plan 40).
2. **`accounting` widens from "the ledger" to the finance department's documents** (expense voucher, recurring cost, till session, cash transfer, budget) - the owner's decision; plus a **new location capability** `SPEND`. No new module, no layer-matrix change.
3. **Account classification** (`statement_section`, `cost_behavior`) on the chart, and the new role `CASH_OVER_SHORT`.
4. **A new column on `journal_entry`** (`due_on`).
5. **A new master, `related_party`, a new nullable column `journal_line.related_party_id` (with the one-partner check widened), and a new account role `RELATED_PARTY_RECEIVABLE`**, for the shareholder current accounts (F2c).
6. **A new contract package `platform/api/close`** (`CloseCheck`) and a new package kind `internal/close` in the modules that contribute checks.
7. **`fiscal_year` gets a close operation for the first time**, new tables `close_run`, `close_check_result`, `close_snapshot`, `close_event`, `statement_layout`, `statement_layout_line`, `recurring_journal`, and new permissions `CLOSE_QUARTER`, `CLOSE_YEAR`, `REOPEN_PERIOD`, `CLOSE_APPROVE`.
8. **Depends on plan 42** (settings and feature switches).

## 12. Decisions for the owner (defaults; "go" accepts all)

| # | Decision | Default |
|---|---|---|
| D-F1 | Expense vouchers, recurring costs, cash sessions, cash transfers and budgets live inside `accounting`; no `expense` module | **decided by the owner, 2026-10-21** (the comparison with Odoo and SAP, which keep daily company spending and the cash journal inside accounting, agrees) |
| D-F2 | Vouchers are recorded when the money is paid (cash, bank, wallet); credit bills for services (electricity billed monthly) are entered as a recurring due that is posted on payment, until a vendor-bill document is justified | **yes** |
| D-F3 | Payee is free text (the module matrix keeps `supplier` for purchasing); a supplier link can be added by a deliberate matrix change later | **yes** |
| D-F4 | Optional approval threshold, default off | **yes** |
| D-F5 | The standard operating accounts are installed on request for existing organizations, automatically for new ones | **yes** |
| D-F6 | Stock losses and gains are shown between gross profit and operating expenses (not inside COGS) | **yes** |
| D-F7 | Year-end closing is a freeze; statements are correct without it | **yes** |
| D-F8 | Order of work: F0, F2, F4 first | **yes** |
| D-F9 | Customer receipts and supplier payments stay created by sales and purchasing (they are steps of a sale / purchase, done by those departments) but are shown with every other money movement in accounting's views; money in that is *not* from a sale (capital, loans, other income) is an accounting document, the other receipt voucher (F2b) | **decided by the owner, 2026-10-21** |
| D-F10 | Three close levels: month (required), quarter (optional, default off), year (required). A quarter is a grouping of three monthly periods (P1-3 ...), not a new calendar; a fiscal year stays twelve periods | **yes** |
| D-F11 | Every close freezes a pack of reports (write-once) and later reads of that period show the frozen version | **yes** |
| D-F12 | Month order is enforced; reopening is allowed for the latest closed period only; a reason is mandatory | **yes**, all three are settings |
| D-F13 | Second-approver (maker-checker) close is available and off by default | **yes** |
| D-F14 | Statement layouts: system layouts read-only, owners clone and edit; unmapped accounts always shown | **yes** |
| D-F15 | Close checks are contributed by each module through an inverted contract, not read by accounting | **yes** |
| D-F16 | The payment voucher pays four purposes (expense, asset, loan repayment, owner payment) with one purpose per voucher; the sensitive three need `ACCOUNTING.CAPITAL_RECORD` and, by default, approval | **yes** |
| D-F17 | Shareholder money is tracked per person through a related-party tag on the ledger lines, with four kinds of balance (capital, loan from the person, advance to the person, drawings), set-off between the same person's balances, and recovery lines for salary deductions | **yes** |
| D-F18 | Capital calls are a memorandum (nothing posted until the money arrives); booking called-up capital is an option for the accountant later | **yes** |
