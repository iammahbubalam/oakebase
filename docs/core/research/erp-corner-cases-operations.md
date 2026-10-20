# Corner cases outside accounting - sales, purchasing, inventory, catalog, CRM, suppliers, structure, identity, platform

Status: **research, 2026-10-21** - the second half of the corner-case study (the first half is `erp-corner-cases.md`, accounting and analytics). Same method: each case is a situation ordinary businesses meet, compared with SAP, Oracle, Dynamics 365, NetSuite, Odoo and Tally, checked against the code at commit `8b73d00`, with a verdict. The engines it calls for are added to `docs/core/architecture/04-universal-engines.md` (E10-E16).

Verdict codes as in the first study: **OK** · **P4x** a plan already covers it · **E1-E16** an engine of architecture 04 absorbs it · **LATER** own plan, nothing blocks it · **OUT** deliberately not, with the reason.

---

## 1. Findings that matter most

| # | Finding | Evidence | Consequence | Where it goes |
|---|---|---|---|---|
| O-1 | **Pricing is two lookups**: a customer's own price, else the one list price per product. The customer's *price category* (BULK / RETAIL) is stored and **never used**. No dated price lists, no quantity breaks, no promotions, no price per unit of measure on the list. | `SalesPriceBook` (`PriceSource.CUSTOMER` / `CATALOG`); `price_list_unique (organization_id, product_id)`; `PriceCategory` referenced only by the customer module | Every distributor sells at different prices to shops, wholesalers and institutions, by quantity and by season. | **E10 pricing engine** |
| O-2 | **Raw-milk purchase prices depend on quality** (fat %, SNF %) in dairy - and there is no way to express a price as a formula of measured values. | no quality fields on goods receipts | The core of the owner's supply chain (individual farmers, twice-daily collection) cannot be priced. | **E10 + E4** (formula prices), quality readings on receipts |
| O-3 | **Returnable packaging** (crates, cans, bottles) given to shops and taken back has no record. | none | Crates are money; a shop that keeps 40 crates is a loss nobody sees. | **E3** generalised to quantity balances per party |
| O-4 | **Categories are flat** (no parent), so "Dairy > Milk > Pasteurised" reporting and rules by category group are impossible. | `catalog.category` has no parent | Analytics and account determination by category tree are crippled. | catalog change (small) |
| O-5 | **No notification of anything** - no SMS to a customer, no alert to a manager, no email of a statement. The outbox table exists but nothing writes or drains it. | grep; `platform.outbox` unused | Alerts (plan 40), approvals (E5), dunning, delivery messages all need it. | **E13 events and notifications** |
| O-6 | **No files**: no photo of a receipt, no scanned supplier bill, no delivery proof. | no storage | Auditors and owners expect evidence attached to vouchers. | **E15 files** |
| O-7 | **Bulk data is one go-live script** - no reusable import / export for price updates, stock counts, opening balances, or exporting any list. | `scripts/import` only | Every module will otherwise grow its own importer. | **E14 data exchange** |
| O-8 | **Addresses and contacts are built twice** (customer and supplier each have their own tables, services, guards and the same backlog bugs). | `customer_address` / `supplier_address`, `customer_contact` / `supplier_contact`; backlog items duplicated for both | Two copies of the same defects (archived parent still editable, unbounded lists). | **shared contact component** (architecture 04, section 3) |
| O-9 | **Units: conversions are per product only** (`uom_conversion (product_id, from, to)`); no global conversions (1 kg = 1000 g), no pack hierarchy (crate = 24 bottles = 12 L), no reporting unit (litre-equivalent). | `V6` | Analytics cannot add milk and ghee in a common unit; every new pack needs per-product rows. | **E11 units and measures** |
| O-10 | **No printable documents** (invoice, delivery challan, receipt, Mushak forms, 80 mm thermal slips). | none in backend; web pages only | A counter sale without a printed receipt is not a sale in this market. | **E16 document output** |
| O-11 | **Stale backlog entry**: `BACKLOG.md` still lists "P0 - stock adjustments never post to the general ledger" although plan 26 built `StockJournal`. | `inventory/internal/service/StockJournal.java` | Docs drift; misleads the next session. | fix the backlog entry |

---

## 2. The cases

### 2.1 Sales and distribution

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| SO-01 | Different price for shops, wholesalers, institutions | price lists per customer group | category stored, unused | **E10** |
| SO-02 | Quantity breaks (10+ crates cheaper) | scales | none | **E10** |
| SO-03 | Seasonal / promotional prices with dates | validity periods, promotions | customer price has a start date only | **E10** |
| SO-04 | "Buy 10 get 1", bundle offers | free-goods determination | none | **E10** (+ plan 43 X6 free lines) |
| SO-05 | Minimum price / margin floor, discount limits per role | pricing authorisations | none | **E10** limits + **E5** approval |
| SO-06 | Order taken in crates, stock kept in litres | sales unit vs base unit | entered quantity converted to base (`UomConverter`) | **OK**; pack hierarchy **E11** |
| SO-07 | Standing daily / weekly orders | scheduling agreements | recurring order templates with slots | **OK**; moves onto **E6** |
| SO-08 | Van sales: van loaded in the morning, sells, comes back with cash, returns and leftover stock | route accounting | a van can be a location (sell + hold stock); no end-of-day settlement | **P41-F7** cash session per van + transfer back; screen **LATER** |
| SO-09 | Route / beat planning, delivery sequence | route management | demand per day; customer map points exist | **LATER** (routes as a dimension, plan 43 X2) |
| SO-10 | Proof of delivery (signature, photo, GPS) | POD | none | **E15** + mobile **LATER** |
| SO-11 | Back-orders when stock is short | backorder handling | order stays partly delivered | **OK** |
| SO-12 | Order cancellation after partial delivery | close short | cancel / close exist | **OK** |
| SO-13 | Credit hold with manager override | credit management | refusal at confirmation, no override | **E5** approval policy |
| SO-14 | Sale or return, daily returns | returns | defect (inventory gain) | **P43-X5** |
| SO-15 | Returnable crates / cans / bottles, deposits | returnable packaging | none | **E3** quantity balances (O-3) |
| SO-16 | Quotation -> order | quotations | none | **LATER** (draft orders cover simple cases) |
| SO-17 | Salesperson on a document, commission | sales employee, commission | account manager on the customer only | **LATER** |
| SO-18 | Counter sale offline when the internet drops | offline POS | online only | **OUT** for now (spec Q-2; UUIDv7 keeps the door open) |
| SO-19 | Printed invoice / challan / 80 mm receipt | output determination | none | **E16** |
| SO-20 | Order / delivery SMS to the customer | output via SMS | none | **E13** |

### 2.2 Purchasing and raw-material collection

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| PO-01 | Twice-daily milk collection from many farmers | collection centres, shifts | goods receipt or direct purchase per delivery | **OK** mechanically; a fast collection screen **LATER** |
| PO-02 | Price by quality (fat %, SNF %) | quality-based pricing | none | **E10 + E4** formula price; quality readings on the receipt line |
| PO-03 | Farmers paid every 10 or 15 days in one settlement | periodic settlement | one payment per bill | **P43-X3** (one payment, many bills) + **E6** settlement cycle |
| PO-04 | Supplier price lists with dates | purchase info records | none | **E10** (purchase side) |
| PO-05 | Purchase requisition -> approval -> PO | requisitions | PO only; approve is one hard-coded step | **E5** policies; requisition **LATER** |
| PO-06 | Approval chain by amount | release strategies | single approve | **E5** |
| PO-07 | Partial receipts, over-receipt tolerance | tolerances | partial yes; over-receipt guarded | **OK**; tolerance as a setting |
| PO-08 | Receiving quality check, rejection | quality inspection | none | **LATER** (a quarantine place + return, plan 43 X5) |
| PO-09 | Landed cost, imports | landed cost | none | **LATER** |
| PO-10 | Service bills, price variance, returns to supplier | standard | refused / none | **P43-X5, X6** |
| PO-11 | Supplier rating (price, lead time, quality) | vendor evaluation | none | **P40** analytics scorecard |

### 2.3 Inventory and warehouse

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| IN-01 | Earliest-expiry-first picking | FEFO strategy | inside reservations only | **E12** strategy per product / place (FEFO, FIFO, manual) |
| IN-02 | Min / max per place, reorder suggestions | replenishment | one company-wide `reorder_point`, unread | **E12** + plan 40 analytics |
| IN-03 | Stock reserved but on hand drops below it | alerts | no alert (backlog) | **E7** control + **E13** alert |
| IN-04 | Quarantine / blocked / damaged stock | stock types | batch can be blocked; places by capability | **OK** (a non-selling place) |
| IN-05 | Bins / shelves inside a store | bin management | none | **OUT** now (CLAUDE.md deferred) |
| IN-06 | Serial numbers | serials | none | **OUT** now (deferred) |
| IN-07 | Transfers: send back from transit, partial receipt, oldest batch at dispatch, shipment details | transfer orders | backlog R1-R9 | **LATER** (plan 24 list) |
| IN-08 | Cycle counts on a schedule | cycle counting | counts exist, no schedule | **E6** |
| IN-09 | Write down near-expiry stock in value | revaluation | impossible | **LATER** (study 1, finding 9) |
| IN-10 | Production (milk -> ghee) | production orders | deferred Phase 6 | **LATER** |
| IN-11 | Crates and cans as stock *and* as customer balances | returnable packaging | none | **E3** quantity balances |
| IN-12 | Temperature / cold chain | IoT | none | **OUT** |
| IN-13 | Stock in different units at different places | units | base unit everywhere | **OK** |

### 2.4 Catalog and units

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| CA-01 | Category tree | hierarchy | flat | **catalog change** (parent + depth limit) |
| CA-02 | Variants (500 ml / 1 L, flavours) | variants | `parent_product_id` exists | **OK** basic |
| CA-03 | Pack hierarchy (bottle -> crate -> pallet) | packaging hierarchy | per-product conversions | **E11** |
| CA-04 | Global conversions (kg <-> g) | unit conversions | per product only | **E11** |
| CA-05 | Reporting unit (litre-equivalent) | alternative units | none | **E11** |
| CA-06 | Product kind: stocked / service / non-stock / returnable container | item types | stocked only | **P43-X6** + returnable (O-3) |
| CA-07 | Barcodes per pack | GTIN per unit | one barcode per product | **E11** (barcode per pack) |
| CA-08 | Product specific attributes (fat %, shelf temp) | classification | `attributes jsonb`, unvalidated | **LATER** custom fields (plan 42 D-C3) |

### 2.5 Customers (CRM) and suppliers

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| CU-01 | Leads -> prospects -> customers | CRM pipeline | stages and interactions exist | **OK** basic |
| CU-02 | Follow-up tasks and reminders | activities | interactions only, no due tasks | **E6** + **E13** |
| CU-03 | Customer hierarchy (chain head office pays for its shops) | sold-to / bill-to / ship-to | none | **LATER** (bill-to party on documents) |
| CU-04 | Segments for prices, routes, reports | customer groups | category, price category (unused) | **E10** groups + plan 40 segments |
| CU-05 | SMS / WhatsApp campaigns | marketing | none | **LATER** on **E13** |
| CU-06 | Same company is customer and supplier | business partner | separate records (accepted) | **LATER** contra (study 1) |
| CU-07 | Addresses and contacts | one partner component | duplicated per module (O-8) | **shared component** |
| SU-01 | Farmer onboarding with mobile banking | vendor master | supported (kind, mobile banking) | **OK** |
| SU-02 | Supplier portal | portals | none (backlog) | **LATER** |
| SU-03 | Bank details visible to every reader | field security | yes (backlog) | **LATER** field sensitivity (plan 40 domains) |

### 2.6 Structure, identity, security

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| OR-01 | Regions, branches, places with capabilities | org structure | org units + locations + capabilities | **OK** (strong) |
| OR-02 | Group of companies, super admin above them | multi-company | plan 39 | **P39** |
| ID-01 | Approval rights by amount | authorisation limits | none | **E5** |
| ID-02 | Two-factor sign-in for admins | MFA | none | **LATER** |
| ID-03 | Integration users / API keys | technical users | none | **LATER** (with E14 integrations) |
| ID-04 | Hide cost / bank fields from some roles | field security | none | **LATER** (sensitivity classes, plan 40 pattern) |
| ID-05 | Delegation while on leave | substitutes | none | **LATER** (E5 delegate) |
| ID-06 | Login history, sessions | audit | sessions, audit | **OK** |

### 2.7 Platform services

| ID | Corner case | Big-ERP practice | Oakebase today | Verdict |
|---|---|---|---|---|
| PL-01 | Something happened -> tell someone (approval waiting, stock low, payment overdue) | event-driven notifications | none | **E13** |
| PL-02 | Attach files to any document | attachments | none | **E15** |
| PL-03 | Import / export any list, templates, validate-then-apply | data exchange | go-live script only | **E14** |
| PL-04 | Print and PDF of any document, branded, Bangla | output management | none | **E16** |
| PL-05 | Webhooks / integration with e-commerce, bKash, SMS gateways | integration hub | none | **LATER** on **E13 + E14** |
| PL-06 | Bangla user interface | localisation | English | **LATER** (web i18n; backend messages keyed by error code already) |
| PL-07 | Search across documents by number / party | global search | per-list `q` | **OK** per list; global **LATER** |
| PL-08 | Background jobs visible and retryable | job monitor | several `@Scheduled` sweepers | **E6** runs them, with a job log |
| PL-09 | Everything configurable without code | settings | none | **P42** |

---

## 3. The universal engines this calls for (added to architecture 04)

| Engine | Absorbs | Users |
|---|---|---|
| **E10 Pricing and discounts** | O-1, O-2, SO-01..05, PO-02, PO-04, CU-04 | sales, purchasing, counter sale |
| **E11 Units and measures** | O-9, CA-03..05, CA-07 | catalog, sales, purchasing, inventory, analytics |
| **E12 Stock rules** | IN-01, IN-02, IN-08 | inventory, sales, purchasing |
| **E13 Events and notifications** (the outbox, finally drained) | O-5, PL-01, SO-20, CU-02, alerts, approvals | every module |
| **E14 Data exchange** | O-7, PL-03, opening balances | every module |
| **E15 Files** | O-6, PL-02, SO-10 | every module |
| **E16 Document output** | O-10, PL-04, SO-19 | sales, purchasing, accounting, inventory |
| **Shared contact component** | O-8, CU-07 | customer, supplier, organization |
| **E3 extended to quantity balances** | O-3, SO-15, IN-11 | sales, accounting |

## 4. What fits now, honestly

With architecture 04 (E1-E16) and plans 40-43, a **dairy / food distributor** runs end to end except production (milk -> ghee, Phase 6) and VAT. **Retail chains, wholesalers, service companies and pharmacies** fit except their specialised modules (loyalty and offline POS; dated pricing becomes possible with E10; serials for pharmacy). **Importers, manufacturers and restaurants** still need their own modules (multi-currency and letters of credit; production and BOM; recipes). Those are the remaining distance to "80-90 % of businesses", and each becomes mostly configuration on the engines plus its own master data.
