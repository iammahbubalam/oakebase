# Corner cases a real ERP must survive - Oakebase measured against the big systems

Status: **research, 2026-10-21**, input to plans 40-43. Owner's goal: *"build a system that fits at least 80-90 % of business cases; take inspiration from big ERP systems; find every corner case; make accounting and analytics robust and flexible."*

Method. Every case below is a situation that happens in ordinary businesses (most of them weekly in a distributor or a shop chain). For each: how the large systems handle it (SAP S/4HANA, Oracle, Microsoft Dynamics 365, NetSuite, Odoo, and **Tally**, which most accountants in Bangladesh already use), what Oakebase does **today** (checked in the code and schema at commit `8b73d00`, not recalled), and the verdict: already fine, covered by a plan, a structural change to make **now**, a feature for later, or deliberately out.

Verdict codes: **OK** works today · **P41-Fn** / **P40** / **P42** covered by that plan · **P43-Xn** plan 43 (the finance-core changes this study leads to) · **LATER** needs its own plan, nothing in today's design blocks it · **OUT** deliberately not done, with the reason.

---

## 1. What the study found - the ten things that matter most

Seven are **defects or hard limits in code that already runs**; three are **structural choices that are cheap now and expensive later**.

| # | Finding | Evidence | Why it matters | Fix |
|---|---|---|---|---|
| 1 | **A customer return is booked as income.** A return is a stock adjustment `CUSTOMER_RETURN`, posted **Dr Inventory / Cr Inventory Gain**; the sale's revenue and the customer's receivable are never reduced. | `StockPostingPolicy.gainOrOpening` | Revenue, gross profit and receivables are all overstated, and "inventory gain" is fiction. In dairy distribution returns happen daily. | P43-X5 (credit notes) |
| 2 | **A receipt must name exactly one invoice.** No advance before an invoice, no one receipt for several invoices, an overpayment is refused, no split tender (part cash, part bKash). | `CustomerReceiptService.resolvePaidDocument`; `payment_allocation_payment_unique`; `ALLOCATION_EXCEEDS_REMAINING_BALANCE` | The commonest collection patterns cannot be entered; clerks will invent workarounds that corrupt the ledger. | P43-X3 (open items) |
| 3 | **A supplier invoice must match a goods receipt line, at the same price.** No bill for a service, rent or transport on credit; a supplier who bills a different price is refused. | `supplier_invoice_line.goods_receipt_line_id NOT NULL`; `SupplierInvoice` refuses `unitCost != grnUnitCost` | Real suppliers correct prices, add freight, bill services monthly. | P43-X6 |
| 4 | **A sales invoice can only bill delivered stock lines.** No delivery charge, no service, no price adjustment line. | `sales_invoice_line.delivery_line_id NOT NULL` | A delivery fee or an installation charge cannot be invoiced at all. | P43-X6 |
| 5 | **A manual journal can post straight into control accounts** (receivables, payables, inventory, goods-received-not-invoiced) with no party. | `ManualJournalService` checks only "postable and active" | One hand entry breaks the customer / supplier ledgers and the stock-equals-ledger control (test 10). Every large ERP blocks this (SAP "reconciliation accounts"). | P43-X0 |
| 6 | **One account per posting role per company.** All sales revenue in one account, all COGS in one, one cash, one bank. | `account_role_unique`, `LedgerQuery.requireAccountFor(org, role)` (at the time of this study; now `AccountDetermination`, core plan 43 X1) | No "Milk sales" vs "Ghee sales", no per-branch cash, no per-wallet bank. Every large ERP has *account determination*. | P43-X1 |
| 7 | **No discounts, no rounding, price-inclusive VAT refused on purchases.** | grep; `PRICE_INCLUSIVE_TAX_NOT_SUPPORTED` | Discounts are universal in distribution. | P43-X4, X6 |
| 8 | **The ledger line has no currency amount, tax code, line due date or validated dimensions.** | `V10 journal_line` | Rule 19: an append-only ledger cannot be back-filled. If these arrive later, years of history will lack them (multi-currency imports, VAT returns, instalment aging, cost centres). Adding nullable columns *now* costs almost nothing. | P43-X0 |
| 9 | **A stock movement cannot change value without changing quantity** (`quantity <> 0`). | `V9 stock_movement_quantity_not_zero` | Writing down near-expiry or damaged stock to what it will sell for (a standard accounting requirement) is impossible. | LATER (inventory revaluation plan) |
| 10 | **Shareholder, staff and other related-party money has no per-person record.** | `journal_line` tags customer / supplier only | Capital, loans, advances and set-off cannot be reported per person. | P41-F2c |

---

## 2. Ideas borrowed from the big systems (the design principles behind plan 43)

| Idea | Where it comes from | What it becomes here |
|---|---|---|
| **One journal line carries every analysis dimension** | SAP universal journal (ACDOCA), NetSuite segments, Odoo analytic distribution | the journal line gains validated *financial dimensions* and reserved columns for currency and tax (X0, X2) |
| **Configurable financial dimensions with rules per account** ("fuel needs a vehicle") | Dynamics 365 financial dimensions and account structures, Oracle chart-of-accounts segments | `accounting.dimension` + values + account rules (X2) |
| **Account determination** - which account a business event posts to depends on product category, place, customer group, payment method | SAP account determination, Dynamics posting profiles, Odoo product-category accounts, NetSuite item accounts | posting profiles with most-specific-wins rules (X1) |
| **Reconciliation (control) accounts only their sub-ledger may post to** | SAP, Dynamics, Oracle | `posting_restriction = SYSTEM_ONLY` on control accounts (X0) |
| **Open-item clearing ("bill-wise")** - a payment is applied to any number of invoices, part-paid, left on account as an advance, applied later, unapplied | Tally bill-wise (New Ref / Against Ref / Advance / On Account), SAP clearing, Odoo outstanding credits | the open-item engine (X3) - **always explicit, never automatic**, as the owner required in plan 13 |
| **Payment terms with instalments; due date per line** | SAP, Odoo payment terms | due date on the receivable / payable **line** (X0, X3) |
| **Payment differences: tolerance, fees, discounts, withholding, write-off** | SAP tolerance groups, Odoo write-off models | adjustment lines on receipts and payments (X4) |
| **Credit and debit notes linked to the original document** | every ERP; Tally "Credit Note / Debit Note" vouchers | X5 |
| **Voucher types** (Contra, Payment, Receipt, Journal, Sales, Purchase, Credit Note, Debit Note) | Tally - the vocabulary Bangladeshi accountants think in | the documents of plans 41 and 43 map one to one (section 4) |
| **Operations close before accounting close** | SAP posting-period variants by account type | two-step period close (X7) |
| **Cheque life cycle** (received, deposited, cleared, bounced; post-dated) | Tally post-dated vouchers, Odoo / SAP cheque management | cheque register (X8) |
| **Opening balances by open item, not by total** | every migration toolkit | X9 |
| **Settings, not code, for local practice** | all of them (localisations) | plan 42 |

---

## 3. The cases

### 3.1 Ledger and posting core

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| AL-01 | A posted entry is wrong | reversal document, never an edit | append-only, database-enforced; reversal entries | **OK** |
| AL-02 | Work is keyed days after it happened | posting date ≠ entry date, period checks | `occurred_at` ≠ `created_at`, back-date window, period lock | **OK** |
| AL-03 | Supplier's invoice date differs from the posting date (VAT period is the invoice's) | document date, posting date, tax date | supplier invoice has `invoice_date`; ledger has only `occurred_at` | **LATER** with VAT (tax date); documents already carry their own date |
| AL-04 | Amounts in USD for an import | document currency + local currency on each line | `currency_code` column only (always BDT) | **P43-X0**: add `transaction_currency`, `transaction_amount`, `exchange_rate` now (nullable); FX features LATER |
| AL-05 | VAT return needs taxable base per rate | tax code and base on lines | none on the ledger | **P43-X0**: add `tax_code_id`, `tax_base` now; VAT LATER |
| AL-06 | 50 % due now, 50 % in 30 days | instalment payment terms, due date per item | no due date anywhere on sales; plan 41 put it on the entry | **P43-X0/X3**: due date on the *line* (supersedes P41-F5's entry-level column) |
| AL-07 | Cost centre, vehicle, route, campaign, department analysis | financial dimensions with rules | `dimensions jsonb` exists, unvalidated, unread; `project_id` unused | **P43-X2** |
| AL-08 | Someone posts to receivables by hand without a customer | reconciliation accounts blocked | **allowed** | **P43-X0** (finding 5) |
| AL-09 | Quantity on ledger lines (litres) | SAP has it | none | **OUT**: quantities live in the sales and stock facts; analytics joins them (plan 40) |
| AL-10 | Balance sheet per branch that balances by itself | SAP document splitting | place on every line of a document; organization-level documents fall in *Unallocated* | **LATER** if the owner wants self-balancing branches (needs inter-branch due-to / due-from) |
| AL-11 | Rounding: tax per line vs per invoice; cash to the nearest taka | rounding accounts | none | **P43-X6** (rounding account role; cash-rounding setting) |
| AL-12 | Recurring and auto-reversing accruals | recurring documents; reverse-on-first-day | none (plan 41 has recurring journals) | **P41-F3** + **P43-X7** (auto-reverse flag) |
| AL-13 | Reverse a document whose period is closed | choose the reversal date | reversal must land in an open period; date chosen by the caller | **P43-X7**: default to the first open date, keep the link to the original |
| AL-14 | Statistical figures (head-count, floor area) | statistical key figures | none | **R1** location attributes for analytics (plan 40); **OUT** of the ledger |
| AL-15 | Ledger growth over years | archiving, partitioning | partition plan in spec section 7.4 | **LATER** (measured) |

### 3.2 Chart of accounts, account determination, dimensions

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| CA-01 | Separate revenue for milk, ghee, cheese | account by product category | one `SALES_REVENUE` | **P43-X1** |
| CA-02 | COGS and inventory per category or warehouse | same | one each | **P43-X1** |
| CA-03 | Cash per shop, bank per account, wallet per provider | bank/cash journals | one `CASH`, one `BANK`; mobile banking into bank | **P43-X1** (absorbs P41-F1) |
| CA-04 | Sales returns shown separately from sales | contra-revenue account | none | **P43-X5** (`SALES_RETURNS` role) |
| CA-05 | Discount allowed / received | discount accounts | none | **P43-X4/X6** |
| CA-06 | Statement mapping, cost behaviour | account groups, financial-statement versions | none | **P41-F0, F4b** |
| CA-07 | An account must carry a vehicle / a cost centre | account structures | no rule | **P43-X2** |
| CA-08 | Control accounts must not be posted by hand | reconciliation accounts | not enforced | **P43-X0** |
| CA-09 | Different chart for a service business vs a distributor | localisation templates | one standard chart | **LATER**: chart templates as data (plan 42 profiles) |
| CA-10 | Statutory layout (Companies Act schedule, IFRS for SMEs) | localised reports | none | **P41-F4b** layouts can model it |
| CA-11 | Merge or retire an account mid-year | block + reclassify | archive exists; reclass by journal | **OK**; merge tool **LATER** |

### 3.3 Periods, closing, corrections

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| PC-01 | Month / quarter / year close with checks | close cockpits | a flag per month; nothing closes a year | **P41-F8** |
| PC-02 | Shops stop on the 1st, accountant adjusts until the 7th | posting periods by account type | one status per period | **P43-X7**: *operations closed* then *closed* |
| PC-03 | Auditor's adjustments after year end | special periods 13-16 | 12 periods only | **P43-X7**: controlled reopen of period 12 with an `AUDIT_ADJUSTMENT` flag; **no** period 13 (decision) |
| PC-04 | First year shorter or longer (company formed mid-year; year-end changed) | shortened fiscal year | every year is exactly 12 months from its start | **LATER**: variable first / transition year |
| PC-05 | Goods delivered in September, invoiced in October | accrue revenue at delivery or at month end | cost at delivery, revenue at invoice: September shows cost without revenue | **P43-X7**: policy setting - invoice basis (default) or auto-reversing *unbilled revenue* accrual at period end; close warning (P41-F8) either way |
| PC-06 | Goods received not invoiced at month end | GRNI accrual | `GRNI` by design | **OK** |
| PC-07 | Correcting a document in a closed period | correction in the current period with a reference | must reopen | **P43-X7** (reversal date) |
| PC-08 | Reopen leaves a trail | change logs | reopen audited, no reason | **P41-F8** |

### 3.4 Receivables and receipts

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| AR-01 | One payment for several invoices | clearing / bill-wise | impossible | **P43-X3** |
| AR-02 | Part payment | partial clearing | allowed | **OK** |
| AR-03 | Advance before the invoice | on-account / advance | impossible | **P43-X3** |
| AR-04 | Customer pays more than owed | credit balance | refused | **P43-X3** (excess on account) |
| AR-05 | Apply an old advance to a new invoice | apply outstanding credits | n/a | **P43-X3** |
| AR-06 | Undo a wrong allocation | reset clearing | allocation permanent, one per payment | **P43-X3** (unapply = compensating row, audited) |
| AR-07 | Pays 4 995 for 5 000 | tolerance write-off | refused or left open | **P43-X4** |
| AR-08 | bKash fee deducted from what arrives | fee lines | n/a | **P43-X4** |
| AR-09 | Part cash, part bKash at the counter | split tender | one method per receipt | **P43-X3** (tenders on a receipt; quick sale accepts several) |
| AR-10 | Refund a credit balance | customer refund | n/a | **P43-X3** |
| AR-11 | Post-dated cheque, bounced cheque | cheque register / PDC | `CHEQUE` method posts straight to bank | **P43-X8** |
| AR-12 | Instalment terms | payment terms | n/a | **P43-X3** |
| AR-13 | Block a customer who is 60 days overdue | credit management | credit limit at confirmation only | **LATER** (rule as a setting once aging exists) |
| AR-14 | Write off a bad debt | write-off with approval | n/a | **P43-X4** (write-off adjustment, approval) |
| AR-15 | Interest on overdue | dunning interest | none | **OUT** (not this market's practice) |
| AR-16 | Statement with open items and aging | standard | statement without aging | **P41-F5 / P43-X3** |
| AR-17 | Customer is also a supplier: net the two | contra settlement | separate records, no link (accepted 2026-09) | **LATER**: optional party link + contra settlement |
| AR-18 | Reminder letters / SMS | dunning | no messaging | **LATER** |
| AR-19 | Opening receivables with original dates | migration of open items | only an opening total | **P43-X9** |

### 3.5 Sales documents, pricing, returns

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| SD-01 | Return with restock | return order + credit memo | books **inventory gain** (finding 1) | **P43-X5** |
| SD-02 | Return of damaged / expired goods | credit memo + scrap | same defect | **P43-X5** (to loss, or to a return-to-supplier location) |
| SD-03 | Sale or return: shops return unsold milk next morning | returns against deliveries | same defect | **P43-X5**; analytics return rate (plan 40) |
| SD-04 | Price correction after invoicing | credit / debit memo without goods | none | **P43-X5** |
| SD-05 | Line, invoice and scheme discounts | pricing conditions | none | **P43-X6** (gross, discount, net per line; discount account) |
| SD-06 | Free goods ("10 + 1") and samples | free-of-charge items | a zero price is allowed, unflagged | **P43-X6** (`free` reason; cost to a promotion account) |
| SD-07 | Delivery charge on an invoice | charge lines | impossible (finding 4) | **P43-X6** |
| SD-08 | Selling a service | non-stock items | catalog has no item type | **P43-X6** (product kind `STOCKED` / `SERVICE` / `NON_STOCK`) |
| SD-09 | Invoice before delivery / pro-forma | down-payment requests | impossible | **LATER** (pro-forma as a non-posting document); advances via X3 now |
| SD-10 | Dated price lists, quantity breaks, group prices | pricing engine | one current price + customer price with a start date | **LATER** (pricing plan); R1 price history (plan 40) |
| SD-11 | Cash rounding | rounding rules | none | **P43-X6** |
| SD-12 | Reverse a posted invoice | cancel with credit memo | no invoice reversal | **P43-X5** (full credit note) |
| SD-13 | Consignment stock at a customer | consignment process | possible: an organization-owned location at the customer, transfer, invoice on report | **OK as a pattern**; documented |
| SD-14 | Salesperson commission | commission plans | account manager only | **LATER** |
| SD-15 | VAT on sales (Mushak 6.3) | localisation | deferred, blocked on an accountant | **LATER**; hooks in X0 |
| SD-16 | Partial invoicing, several invoices per delivery | standard | supported | **OK** |

### 3.6 Payables and purchasing

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| AP-01 | Monthly bill for a service on credit | invoice without receipt | impossible (finding 3) | **P43-X6** (service lines on supplier invoices, in purchasing) |
| AP-02 | One payment for several bills | clearing | impossible | **P43-X3** |
| AP-03 | Advance to a supplier | down payment | impossible | **P43-X3** |
| AP-04 | Return goods to a supplier | debit memo | none | **P43-X5** |
| AP-05 | Supplier bills a different price than received | price-difference account / revalue stock | **refused** | **P43-X6**: within a tolerance (setting), the difference posts to a *purchase price variance* account; beyond it, refused |
| AP-06 | VAT / tax deducted at source on payment (VDS, TDS) | withholding tax | none | **P43-X4** hooks (withholding lines to liability accounts); full rules **LATER** with VAT |
| AP-07 | Freight, duty, C&F on imports | landed cost | none | **LATER** (with FX / imports) |
| AP-08 | Cheques issued, not yet cleared | cheque register | none (no `CHEQUE` method on supplier payments) | **P43-X8** |
| AP-09 | Early-payment discount | cash discount | none | **P43-X4** |
| AP-10 | Price-inclusive VAT on a purchase | standard | refused | **LATER** (VAT plan) |
| AP-11 | Opening payables with original dates | migration | none | **P43-X9** |

### 3.7 Cash, bank, cheques, wallets

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| CB-01 | Several banks, several wallets, a till per shop | cash / bank journals | one cash, one bank | **P43-X1** |
| CB-02 | Cash deposit, bank to bank, wallet top-up | contra voucher | manual journal | **P41-F7** |
| CB-03 | Petty-cash float topped up weekly | imprest | manual | **P41-F2/F7** |
| CB-04 | Cheque register: received, deposited, cleared, bounced; post-dated | standard | none | **P43-X8** |
| CB-05 | Bank reconciliation | statement import and matching | none | **LATER** (own plan; X8 records clearing dates) |
| CB-06 | Card terminal settles two days later, minus a fee | clearing account + fee | none | **P43-X1/X4** (clearing settlement account, fee lines) |
| CB-07 | Till over / short | cash count | none | **P41-F7** |
| CB-08 | Overdraft, bank loan with instalments | loan management | none | **LATER** (loans register, extends P41-F2c to banks) |

### 3.8 Inventory valuation (only where it touches the books)

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| IV-01 | One costing method | configurable | moving average, decided once | **OK** (CLAUDE.md) |
| IV-02 | Cost of a returned item | original cost | n/a | **P43-X5** (return at the original delivery cost) |
| IV-03 | Write down near-expiry stock to what it will fetch | revaluation | impossible (finding 9) | **LATER** (value-only adjustment) |
| IV-04 | Issues while stock is negative, cost corrected when stock arrives | standard-cost true-up | negative stock allowed per place | **verify in the inventory audit** - not proven either way here |
| IV-05 | Staff use stock, samples to the market | goods issue to a cost account | only loss reasons (posts to inventory loss) | **P43-X1** (reasons `INTERNAL_USE`, `SAMPLE` -> expense accounts by rule) |
| IV-06 | Stock and inventory accounts per category or warehouse | account determination | one inventory account | **P43-X1** |
| IV-07 | Production cost roll-up (milk to ghee) | production orders | deferred (Phase 6) | **LATER** |
| IV-08 | Opening stock by batch and expiry | migration | `OPENING_BALANCE` adjustments; the importer loads stock by place | **OK**; batch / expiry columns **P43-X9** |

### 3.9 Owners, related parties, loans, group companies

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| RP-01 | Capital each shareholder must pay; some pay late | capital accounts, calls | none | **P41-F2c** |
| RP-02 | Shareholder lends and withdraws later | shareholder loan | role exists, no per-person record | **P41-F2c** |
| RP-03 | Shareholder or staff borrows from the business | loans to related parties | none | **P41-F2c** |
| RP-04 | Net his advance against his loan | set-off | none | **P41-F2c** |
| RP-05 | Drawings, dividends | equity distribution | role exists | **P41-F2c**; dividend declaration **LATER** |
| RP-06 | Interest on shareholder loans | loan interest | none | **LATER** |
| RP-07 | Sales or transfers between the owner's two companies | intercompany due-to / due-from | none | **LATER** (with plan 39) |
| RP-08 | Group consolidation | eliminations | none | **OUT** for now |

### 3.10 Expenses, employees, payroll

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| EX-01 | Daily expenses with the receipt photo | expense + attachment | none | **P41-F2**; attachments **LATER** (file storage, section 3.15) |
| EX-02 | Employee pays, then claims | expense claims | none | **LATER** (claim posts a payable to the staff member; P41-F2c party) |
| EX-03 | Salary with advance recovery | payroll deductions | none | **P41-F2c** recovery line |
| EX-04 | Eid bonus, overtime | payroll elements | none | **OK** as expense accounts (P41-F0) |
| EX-05 | Payroll with tax, provident fund, payslips | HR / payroll | none | **LATER** (HR module) |
| EX-06 | Insurance paid yearly, expensed monthly | prepaid + recurring release | none | **P41-F2** (asset purpose) + **P41-F3** |
| EX-07 | Electricity used in October, billed in November | accrual, auto-reversed | none | **P43-X7** |
| EX-08 | Head-office cost shared to branches | allocation cycles | none | **LATER** (analytics allocation, plan 40) |

### 3.11 Tax

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| TX-01 | VAT on sales by rate, exempt, zero-rated | tax engine | deferred | **LATER**, hooks **P43-X0** |
| TX-02 | VAT input | tax lines | supplier invoice, exclusive codes only | **OK** (partial) |
| TX-03 | VAT and income tax deducted at source on payments | withholding | none | **P43-X4** hooks, rules **LATER** |
| TX-04 | Supplementary duty, tax returns (Mushak 9.1) | localisation | none | **LATER** |
| TX-05 | Rate changes by date | dated tax codes | one rate per code | **LATER** (research already done) |

### 3.12 Fixed assets, foreign currency, budgets

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| FA-01 | Buy, depreciate, move, sell an asset | asset register | roles only | **P41-F2** purchase + recurring depreciation; register **LATER** |
| FX-01 | Import in USD, letter of credit, exchange difference | multi-currency, LC | none | **LATER**; ledger hooks **P43-X0** |
| BP-01 | Budget, versions, actual vs budget | budgeting | none | **P41-F6** |
| BP-02 | Stop spending above budget | budget control | none | **LATER** |

### 3.13 Opening balances and migration

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| OB-01 | Opening trial balance | opening entry | `OPENING_BALANCE` manual entry | **OK** |
| OB-02 | Open invoices with their original dates (so aging is right on day one) | open-item migration | totals only | **P43-X9** |
| OB-03 | Go-live mid-year with month-by-month P&L for comparisons | period balances import | none | **P43-X9** |
| OB-04 | Stock by batch and expiry; shareholder balances; asset register | migration | opening stock by place (importer); no batch / expiry column, no shareholder or asset files | **P43-X9** |
| OB-05 | Customers, suppliers, products, units, opening stock in bulk | imports | **the go-live importer** (`scripts/import`: check-then-apply through the public API, idempotent) | **OK**; X9 extends it with the files below |

### 3.14 Controls, configuration, numbering

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| CT-01 | Separation of duties, approvals | roles, workflow | roles + scopes; approvals planned | **OK / P41 / P42** |
| CT-02 | Audit trail of every change | change documents | audit log, append-only | **OK** |
| CT-03 | Attach a scanned bill to a voucher | attachments | no file storage | **LATER** (platform file store) |
| CT-04 | Hide purchase cost from counter staff | field security | permission per domain in analytics | **P40**; screens **LATER** |
| CF-01 | Invoice numbers per branch, restarting every fiscal year, with a pattern (`MIR-INV-2627-0001`) | number ranges | `document_sequence` supports a scope and a period key; not configurable | **P43-X10** (settings) |
| CF-02 | Printed invoice with logo, BIN, Bangla | print layouts | none | **LATER** (web / printing) |
| CF-03 | Lakh / crore grouping | locale | none | **P42** setting |

### 3.15 Analytics semantics (plan 40 handles each; listed so nothing is forgotten)

| ID | Corner case | How plan 40 handles it |
|---|---|---|
| AN-01 | Returns and credit notes | net revenue = invoices - credit notes; return rate KPI; after X5 |
| AN-02 | Discounts and free goods | gross, discount, net revenue; free-goods cost separately; after X6 |
| AN-03 | Revenue split over several accounts | metrics read sales facts; the ledger reconciles by account group |
| AN-04 | Reopened period changes a number already reported | frozen close pack vs live, flagged (P41-F8) |
| AN-05 | Product moved to another category | today's structure by default; as-recorded option |
| AN-06 | Branch moved to another region | same rule for places (plan 40 section 5.7) |
| AN-07 | Litres and kilograms together | never summed; optional *reporting unit* factor per product (milk-equivalent) declared as a custom measure |
| AN-08 | Margin of a tiny revenue | ratios suppressed below a configurable denominator |
| AN-09 | Week 53, leap day, partial periods | calendar resolver; `partial` flag |
| AN-10 | Eid moves about 11 days a year | event windows, not calendar dates |
| AN-11 | Target per month, viewed per day | pro-rata by business days |
| AN-12 | Late entries change yesterday | live tier is exact; rollups re-roll the day |
| AN-13 | Several companies | per company, or a group view (plan 39) |
| AN-14 | Shareholder money in cash flow | separated as financing, not operating |
| AN-15 | Negative stock, zero-cost items | flagged in data quality, never hidden |

---

## 4. Tally's voucher types, mapped (so an accountant recognises the system)

| Tally voucher | Oakebase document | Module |
|---|---|---|
| Sales | sales invoice (quick sale: order + delivery + invoice + receipt) | sales |
| Purchase | supplier invoice, direct purchase | purchasing |
| Receipt | customer receipt (with bill-wise allocation, X3); other receipt voucher (P41-F2b) | sales; accounting |
| Payment | supplier payment (X3); payment voucher (P41-F2) | purchasing; accounting |
| Contra | cash transfer (P41-F7) | accounting |
| Journal | manual journal (control accounts protected, X0) | accounting |
| Credit Note | sales return / credit note (X5) | sales |
| Debit Note | purchase return / debit note (X5) | purchasing |
| Bill-wise details: New Ref, Against Ref, Advance, On Account | open-item allocation (X3) | accounting + documents |
| Cost centres / categories | financial dimensions (X2) | accounting |
| Post-dated vouchers | cheque register (X8) | accounting |

## 5. Fit by kind of business (honest, qualitative)

"Fits" = the business can run its daily trading and its books in Oakebase without workarounds that corrupt the ledger.

| Business | Today | After plans 41-43 | Still missing after that |
|---|---|---|---|
| **Dairy / food distributor** (the owner's) | partly: no returns, no advances, no multi-invoice receipts, no expenses | **fits** | production / BOM (ghee from milk), VAT |
| **Retail shop chain** | partly: no discounts, no split tender, no returns | **fits** | loyalty, barcode-label printing, offline POS |
| **Wholesale trader** | partly | **fits** | dated price lists and quantity breaks (pricing plan), VAT |
| **Importer (letters of credit)** | no | partly (ledger is ready for currency) | multi-currency, LC, landed cost |
| **Processor / light manufacturer** | no | partly | production / BOM (Phase 6) |
| **Service company** | no (cannot invoice a service) | **fits** for invoicing and expenses | timesheets, projects billing |
| **Pharmacy** | partly (batches, expiry) | **fits** | VAT, serial numbers, regulatory reports |
| **Restaurant** | no | partly | recipes (BOM), kitchen orders, POS |

With plans 41, 42 and 43 built, the common trading and service businesses fit; the remaining distance to "80-90 % of businesses" is a short list of whole modules - **VAT, multi-currency with imports, production / BOM, payroll, a pricing engine, fixed-asset register, bank reconciliation, attachments** - each its own plan, none blocked by today's design once X0 lands.
