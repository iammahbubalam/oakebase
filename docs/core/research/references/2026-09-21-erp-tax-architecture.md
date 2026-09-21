# Research: how mature ERPs architect VAT/GST/sales-tax handling

Raw research output, 2026-09-21. Feeds `docs/core/research/vat-tax-architecture.md`'s synthesis and
decision. Sources are cited inline throughout.

---

## 1. Tax determination architecture in major ERPs — how "tax code" is structured

**Common pattern across every mature system**: none of them treat "tax code" as one flat table with
a single rate field. They all separate at minimum: (a) a *jurisdiction/regime* concept, (b) a *tax
type* concept, (c) a *rate* that is itself a child/versioned record of the tax, and (d) a *code*
that is really a pointer into that structure, not the rate itself.

**SAP (S/4HANA / ECC)**: Uses the "condition technique" — the same generic engine used for pricing.
Each country has a **tax calculation procedure** (a pipeline of steps) built from **condition
types** (STD VAT, reduced VAT, zero-rated, GST, withholding, etc.), **access sequences** (which
fields — e.g. tax classification of customer × tax classification of material × departure/destination
country — are used to look up a rate) and **account keys** (which map the condition's output to a
G/L account via OB40). A "tax code" (e.g. `A1`, `V0`) is a short identifier that carries: the
procedure it belongs to, one or more condition records (rate + validity dates), a tax type
(input/output), and a flag for jurisdiction-dependence. In jurisdiction-based countries (US, Canada,
Brazil) there is a separate multi-level **tax jurisdiction code** hierarchy (state/county/city)
attached to the customer/ship-to master, orthogonal to the tax code itself.
Sources: [SAP Help – Maintaining Tax Code Condition Records](https://help.sap.com/docs/SAP_ERP_SPV/3318ebc75ddc4d2994ca75b5fe521f24/116bd0531d8b4208e10000000a174cb4.html), [SAP Press – Enterprise Structure Elements for Taxes in S/4HANA](https://blog.sap-press.com/enterprise-structure-elements-for-taxes-within-sap-s4hana), [SAP Help – Tax Jurisdiction Code (USA)](https://help.sap.com/docs/SAP_ERP/3318ebc75ddc4d2994ca75b5fe521f24/ab10e85137d0c80ae10000000a44176d.html), [s4pedia – Tax Determination in SAP SD](https://www.s4pedia.com/post/tax-determination-in-sap-sd).

**Oracle Fusion Tax (formerly E-Business Tax)**: Strict 4-level hierarchy: **Tax Regime → Tax → Tax
Status → Tax Rate**.
- *Tax Regime* = the legal framework in a country/zone (e.g. "US Sales Tax", "UK VAT").
- *Tax* = a specific tax within that regime.
- *Tax Status* = the "applicability state" of the tax (standard, reduced, zero-rated, exempt) — this
  is a distinct object from the rate.
- *Tax Rate* = the actual percentage/amount, attached to a status, and itself has **effective
  start/end dates** and can have jurisdiction-specific overrides.

On top of this sits a **Tax Rules engine** with a documented, ordered evaluation pipeline (this is
the clearest "real tax code needs more than a percentage" evidence found — it's an explicit 9-step
process):
1. Determine applicable tax regimes & candidate taxes
2. Determine place of supply & tax jurisdiction
3. Determine tax applicability
4. Determine tax registration (of the party)
5. Determine tax status
6. Determine tax rate
7. Determine taxable basis
8. Determine tax calculation
9. Determine tax recovery (input VAT reclaim %, separate primary/secondary recovery rates)

Oracle explicitly supports 3 complexity tiers: (1) default-only (no rules, use the tax's default
status/rate + exceptions/exemptions), (2) simple rules (single-factor conditions like "if EU
customer with valid VAT number"), (3) complex multi-factor rules where one tax's taxable base can
depend on another tax's amount (compounding) — and rules always override defaults when both exist.
Sources: [Oracle Fusion Cloud – Tax Determination (26A)](https://docs.oracle.com/en/cloud/saas/financials/26a/fautx/tax-determination.html), [Oracle Fusion Cloud Financials – Using Tax 25A (PDF)](https://docs.oracle.com/en/cloud/saas/financials/25a/fautx/using-tax.pdf), [Fusion Practices – Regime to Rate Flow](https://fusionpractices.com/blog/fusion-tax-regime-to-rate-flow/), [Oracle E-Business Tax User Guide](https://docs.oracle.com/cd/E18727_01/doc.121/e13631/T439959T457433.htm).

**NetSuite (SuiteTax)**: A **tax code** = one rate record for one jurisdiction (rate + type + GL
account). A **tax schedule** = an item-level mapping of item category → applicable tax codes across
multiple nexuses. A **nexus** = where you're registered to collect/remit tax; nexuses can be
hierarchical (country → sub-national, for US/Canada/Brazil). Each nexus is bound to a specific **tax
engine** (SuiteTax lets different nexuses use different calculation engines, including third-party
ones). This is notable: NetSuite architecturally anticipates that domestic tax logic and
cross-border/complex tax logic may need entirely different calculation engines, plugged in per
jurisdiction.
Sources: [NetSuite – Understanding Tax Types and Tax Codes in SuiteTax](https://docs.oracle.com/en/cloud/saas/netsuite/ns-online-help/section_4283869397.html), [NetSuite – Understanding Nexuses in SuiteTax](https://docs.oracle.com/en/cloud/saas/netsuite/ns-online-help/section_4283851663.html), [NetSuite – How Nexus Is Determined on Transactions](https://docs.oracle.com/en/cloud/saas/netsuite/ns-online-help/section_4283864113.html), [RSM – SuiteTax Setup & Implementation Guide](https://technologyblog.rsmus.com/technologies/netsuite/suite-tax-benefit-and-setup/).

**Microsoft Dynamics 365 Finance**: Splits tax code selection into **two independent axes** that get
intersected:
- **Sales tax group** — attached to the *party* (customer/vendor), answers "what taxes could ever
  apply to this party."
- **Item sales tax group** — attached to the *resource* (item/procurement category), answers "what
  taxes could ever apply to this item."
- The actual applicable tax codes for a line = **intersection** of the two groups' code lists.

Each group is just a named set of tax codes; a tax code itself carries rate, ledger posting
accounts, and settlement period. This party×item intersection design is architecturally elegant for
admin configurability (see §6) — a non-developer maintains two small lookup tables instead of a
combinatorial matrix.
Sources: [MS Learn – Set up sales tax groups and item sales tax groups](https://learn.microsoft.com/en-us/dynamics365/finance/general-ledger/tasks/set-up-sales-tax-groups-item-sales-tax-groups), [MS Learn – Sales tax overview](https://learn.microsoft.com/en-us/dynamics365/finance/general-ledger/indirect-taxes-overview).

**Odoo (open source) — `account.tax` model, read directly from source** (`addons/account/models/account_tax.py`,
v17–19, via [GitHub](https://github.com/odoo/odoo/blob/18.0/addons/account/models/account_tax.py) and
[official docs](https://www.odoo.com/documentation/18.0/applications/finance/accounting/taxes.html)).
This is the most concretely inspectable example, so here are its actual fields:
- `name` (translatable label), `description` (rich text), `invoice_label` (customer-facing label,
  can differ from internal name), `active` (soft-disable, doesn't delete — this is how Odoo does
  rate history, see §2)
- `type_tax_use`: enum `sale` / `purchase` / `none` — a tax used only as a child inside a group has
  `none`
- `tax_scope`: optional `service` / `goods` classification
- `country_id`: which country's tax framework this belongs to (computed from company's fiscal
  country, but overridable per fiscal-position localization)
- `company_id`: multi-company ownership
- `amount_type`: enum `percent` / `fixed` / `division` (used to back into a tax-inclusive price) /
  `group` (compound tax, see below)
- `amount`: `float(16,4)` — the rate or fixed value
- `sequence`: int, controls evaluation order when multiple taxes stack
- `price_include` (computed) / `price_include_override` (`tax_included` / `tax_excluded`) — whether
  the tax is baked into the displayed price or added on top
- `include_base_amount`: this tax's amount becomes part of the *base* for higher-sequence taxes
  (this is how compounding/cascading taxes like Quebec's QST-on-GST or Indian cess-on-GST are
  modeled without special-casing)
- `is_base_affected`: whether *this* tax's base can be modified by lower-sequence taxes
- `children_tax_ids` (M2M, only valid when `amount_type='group'`): the set of sub-taxes; nested
  groups are explicitly disallowed and a cycle-check (`_has_cycle()`) prevents circular composition
- `invoice_repartition_line_ids` / `refund_repartition_line_ids`: this is the mechanism that
  separates **"tax code" from "tax account"** cleanly — a tax doesn't post to one hardcoded account,
  it posts to N "repartition lines" each with a percentage and a target account/tax-grid, and
  invoice vs refund distributions are validated to mirror each other (this is exactly how reverse
  charge is modeled: a repartition line with a *negative* factor, output+input netting to zero — see
  §4).
- `tax_group_id`: groups taxes for display/aggregation on the printed invoice (e.g. multiple
  sub-taxes shown as one "VAT 15%" line)
- Cash-basis fields (`tax_exigibility` = `on_invoice` vs `on_payment`,
  `cash_basis_transition_account_id`) — tax becomes due/reportable on payment, not invoice, common
  in cash-accounting jurisdictions.

**Compound-tax computation order** (from the code): fixed-amount taxes first (ascending sequence) →
price-included percent/division taxes (**descending** sequence, because you're peeling tax back out
of an inclusive price from the outside in) → price-excluded taxes (ascending sequence). Taxes are
batched by `(amount_type, price_include, include_base_amount)` compatibility before this ordering is
applied.

**Fields a real tax needs, beyond a flat percentage — synthesized across all 5 systems**: rate value
+ rate *type* (percent/fixed/formula), tax *category/type* (VAT/GST/sales-tax/withholding/cess),
jurisdiction/regime, tax *status* (standard/reduced/zero/exempt — separate object from rate, not a
boolean), price-inclusive/exclusive flag, compounding flags (does this tax's base include another
tax, and vice versa), sequence/order, GL account(s) — plural, via a distribution/repartition
mechanism, not one FK, exemption/exception linkage, effective date range, recovery/reclaim
percentage (input VAT you can actually claim back — not always 100%), and reporting exigibility
(invoice-basis vs cash-basis).

---

## 2. Multi-rate & rate-change-over-time handling

Every system studied uses **date-scoped or immutable-record versioning at the rate level, never
in-place mutation of a live rate**, precisely because historical documents must keep referencing the
rate that was true when they were created.

- **SAP**: Rates live as **condition records** in a table (e.g. `A017`/`KONH`) with `DATAB`
  (valid-from) and `DATBI` (valid-to). Creating a new condition record for the same key **splits**
  the prior record's validity window automatically (old record's valid-to is truncated) rather than
  overwriting it — SAP explicitly warns that entering a new price via a transaction like VK11 "does
  not change the valid-to date of the old condition" unless you go through the automatic split
  logic, and that a naive `31.12.9999` open-ended validity can create ambiguity if a second record
  is added later. The tax **code** itself is stable; only its condition records change over time.
  Documents store which condition record (hence which rate) applied by date at time of posting —
  already-posted documents are untouched.
  Sources: [SAP Blog – Be careful with condition validity end date 31.12.9999](https://blogs.sap.com/2014/10/28/be-careful-when-creating-condition-records-with-validity-end-date-of-31129999/), [SAP Help – Condition Record Validity](https://help.sap.com/docs/SAP_S4HANA_CLOUD/03c04db2a7434731b7fe21dca77440da/c8fef622eed042fba2d0ddb749bac7ac.html).

- **Oracle Fusion Tax**: Tax **rates** are child records of a tax/status with explicit effective
  start/end dates; jurisdiction records likewise carry `Effective From`/`Effective To`. A new rate =
  a new dated record, not an edit of the old one.
  Source: [Oracle Fusion – Tax Determination](https://docs.oracle.com/en/cloud/saas/financials/26a/fautx/tax-determination.html).

- **Odoo**: Deliberately simple — best practice per the official docs is to **archive**
  (`active=False`) the old tax record and **create a brand-new tax record** with the new rate rather
  than editing the rate in place. Historical invoice lines keep their FK to the old (now-archived)
  tax record, so old documents' totals never recompute; archived taxes just disappear from
  new-document pickers.
  Sources: [Odoo 18.0 – Taxes](https://www.odoo.com/documentation/18.0/applications/finance/accounting/taxes.html).

- **Microsoft Dynamics 365 Business Central**: Has a dedicated **VAT Rate Change Tool** — worth
  studying closely because it's the most explicit "how do you cut over a whole business on a
  rate-change date" mechanism found. It does NOT edit rates on posted documents (those keep their
  VAT posting group forever). Instead the recommended flow is: (1) post/close everything possible
  before the switch date, (2) create a *parallel new VAT posting-group setup* for the new rate, (3)
  run the conversion tool which re-points open/unshipped order lines, master data (customer/vendor/item
  VAT posting groups), and journals from the old posting group to the new one. Explicitly **not**
  converted: already-shipped/invoiced lines, posted prepayment invoices (these get a manual
  reconciling entry because VAT paid-on-account was at the old rate but the final invoice is at the
  new rate), partially-shipped warehouse orders, drop-ships, credit memos, return orders. The tool
  has a dry-run ("test conversion") mode with a log table before committing.
  Source: [MS Learn – Managing VAT rate changes (Business Central)](https://learn.microsoft.com/en-us/dynamics365/business-central/finance-how-use-vat-rate-change-tool).

- **QuickBooks Online / Xero**: Both let you pick an **effective date** on a rate edit; the new rate
  applies to transactions dated on/after that date — it's the transaction's business date that
  matters, not the date the change was entered into the system.
  Sources: [QuickBooks – Edit sales tax rates](https://quickbooks.intuit.com/learn-support/en-us/help-article/memorize-transactions/edit-sales-tax-rate-quickbooks-online/L7ivW6TDz_US_en_US), [Xero Central – Change the tax rate on an account](https://central.xero.com/0/article/Change-the-tax-rate-on-an-account-in-your-chart-of-accounts).

**Consensus pattern**: rate is a **dated child record**, not a mutable field on the tax code; a new
rate = a new row with a validity window, old rows are never edited after they've been referenced by
a posted document; documents store an FK to the specific rate/code version that applied at the
business date, so replay/audit never recomputes historical tax at a different rate.

**Adjacent but distinct concept — the "tax point" / time-of-supply**: UK/EU VAT law defines the *tax
point* as the date a transaction becomes taxable, which is not always the invoice date: basic tax
point = date goods are delivered / service performed; but if an invoice is issued within 14 days of
that, the **invoice date** becomes the tax point instead; advance payments create their own tax
point for the amount received.
Sources: [Taxually – What is a Tax Point](https://www.taxually.com/blog/what-is-a-tax-point-understanding-your-vat-obligations), [Marcus Ward – VAT Time of Supply, The Rules](https://www.marcusward.co/vat-time-of-supply-tax-point-the-rules-2/), [Informi – What is the tax point for a transaction including VAT](https://informi.co.uk/finance/what-tax-point-transaction-including-vat-1).

---

## 3. Tax determination logic — lookup table vs rules engine, and admin configurability

- **Dynamics 365 Finance — explicit weighted matching, admin-configurable, no code**: Each
  configurable condition field used in a "Tax group applicability" rule has a **weight of 10**; a
  rule's total weight = 10 × (number of non-blank fields used). At runtime the highest-weight
  matching rule wins (most specific match wins); ties broken by manual reordering. If **no**
  applicability rule is configured, falls back to defaults on the master data. A manual escape hatch
  (`Override sales tax = Yes`) lets a user hand-pick the group for genuine one-offs.
  Source: [MS Learn – Sales tax applicability and sales tax group determination logic](https://learn.microsoft.com/en-us/dynamics365/finance/localizations/global/global-sales-tax-group-determination).

- **Oracle Fusion Tax — priority-ordered rule sets**: direct rate rules (highest priority), then tax
  applicability rules, then defaults as final fallback — a full 3-tier fallback, admin-configurable
  without code, but Oracle explicitly documents this as the *complex* tier and recommends starting
  at tier 1 (defaults + exceptions).
  Source: [Oracle Fusion – Tax Determination](https://docs.oracle.com/en/cloud/saas/financials/26a/fautx/tax-determination.html).

- **ERPNext/Frappe — "Tax Rule" record, condition-based**: A Tax Rule matches on
  Customer/Customer Group/Supplier/Supplier Group/Item/Item Group and, when matched, auto-selects a
  Sales/Purchase Taxes and Charges Template. An Item Tax Template can override the rate for a
  specific item/item group. Simplest of all systems studied — a prioritized list of admin-created
  condition→template mappings, no weighting algorithm, entirely UI-driven, no code.
  Sources: [ERPNext – Tax Rule](https://docs.frappe.io/erpnext/tax-rule), [ERPNext – Item Tax Template](https://docs.frappe.io/erpnext/item-tax-template), [ERPNext – Taxes](https://docs.frappe.io/erpnext/taxes).

**Disagreement/nuance worth flagging**: Oracle's own docs are candid that even they recommend
businesses avoid rules where possible — i.e. the vendors that build the most powerful rules engines
still tell customers a flat lookup + a short exception list beats a rules engine for anything but
genuinely complex multi-jurisdiction operations.

Sources on the "decision table" pattern generally: [Hyperbots – What is a Tax Rule Engine](https://www.hyperbots.com/glossary/tax-rule-engine), [Innovate Tax – Your tax engine is not a rate calculator](https://innovatetax.com/blog/your-tax-engine-is-not-a-rate-calculator/).

---

## 4. Registered vs unregistered party handling

Two structurally different mechanisms, solving different problems:

**(a) "This party doesn't charge/pay this tax at all"** — a master-data-level exemption, resolved
before line-level tax logic runs. Odoo's **Fiscal Positions**: a rule set attached to a partner that
remaps or removes tax entirely for that partner's transactions — a fiscal position can map "standard
VAT" → "nothing" for a class of partner. Legal reality this models (EU SME scheme): businesses under
a turnover threshold can be VAT-exempt — they may invoice without VAT but cannot show VAT on
invoices and cannot reclaim input VAT.
Sources: [Odoo 18.0 – Fiscal positions](https://www.odoo.com/documentation/18.0/applications/finance/accounting/taxes/fiscal_positions.html), [Your Europe – VAT exemptions for SMEs](https://europa.eu/youreurope/business/taxation/vat/vat-exemptions/index_en.htm).

**(b) "This specific transaction still needs tax accounted for, but the counterparty can't/won't do
it"** — reverse charge / self-assessment at the transaction level. India GST's "Reverse Charge on
inward supply from Unregistered Dealers (RCM-URD)": the registered buyer raises a self-invoice on
the unregistered supplier's behalf, pays both sides of the tax themselves, and can claim input
credit once self-assessed tax is paid.
Sources: [ClearTax – Reverse Charge: Buying from Unregistered Dealers](https://cleartax.in/s/reverse-charge-buying-from-unregistered-dealers), [Tally Help – GST Reverse Charge](https://help.tallysolutions.com/docs/te9rel62/Tax_India/gst/acctng_inward_supply_urd_gst_6_0_3.htm).

**Structural takeaway**: (a) and (b) are genuinely different code paths and should not be forced
through one "tax_code" concept. (a) is master-data-level, resolved once. (b) is transaction-level
and self-referential (buyer posts both sides).

---

## 5. Is tax its own bounded context/module?

**No, not in any of the mature general-purpose ERPs studied.** Odoo's `account.tax` model physically
lives inside the `account` (accounting) module, confirmed by reading the actual source file — there
is no standalone Odoo "Tax" app. ERPNext's tax logic lives inside its Accounts module. SAP's tax
computation is a cross-cutting condition-technique procedure invoked from both SD and MM/FI — shared
infrastructure, not a peer business-domain module. Oracle Fusion Tax is the one partial
counterexample (separately packaged), but this reflects Oracle's product packaging for a
multi-tenant, multi-country cloud suite serving thousands of customers — not evidence a
single-tenant, single-jurisdiction ERP needs the same separation.

Third-party tax engines (Avalara, Vertex, ONESOURCE) genuinely are separate services, but the
trigger for reaching for one is consistently described as operating across many jurisdictions with
high rule churn and audit/filing complexity — explicitly not what a single-country, currently-tax-off
business needs.
Sources: [odoo/odoo GitHub – account_tax.py](https://github.com/odoo/odoo/blob/18.0/addons/account/models/account_tax.py), [ERPNext – Taxes](https://docs.frappe.io/erpnext/taxes), [Fonoa – Why a Tax Engine May Be the Right Solution](https://www.fonoa.com/resources/blog/why-a-tax-engine-may-be-the-right-solution-for-your-business).

---

## 6. Configurability

Every mature system converges on the same 3-layer shape:

1. A small, fixed set of *behaviors* chosen via dropdown/enum (percent/fixed/compound/inclusive) —
   the *shape* of tax math is a closed set implemented once in code; admins pick from the set, they
   don't write formulas.
2. A generic condition/matching table for *determination* — plain database rows an admin creates
   through a settings UI, no deploy.
3. A versioned/dated rate table, separate from both, so changing a rate is a pure data operation.

G/L account mapping is itself admin-configurable data (SAP's account-key table, Odoo's repartition
lines, D365's posting groups) — not hardcoded, letting a finance admin redirect where a tax's
liability posts without a code change.

---

## 7. Common architectural mistakes / pitfalls

1. **Rate stored as a mutable field, not a dated child record.** Confirmed as the #1 structural
   mistake by the fact every mature system treats rate-as-of-date as the unit of versioning.
2. **"Tax code" and "tax account" treated as the same thing.** Blocks reverse charge (needs input
   AND output accounts netting to zero) and split taxes (e.g. CGST/SGST).
3. **No separation between "tax status/type" and "tax rate."** A status can have a 0% rate under it
   and still be a real, reportable taxable event (zero-rated) — legally different from "out of
   scope." Conflating them produces wrong VAT returns.
4. **Assuming price-exclusive always.** Extracting tax from an inclusive price is a different
   formula than adding tax to an exclusive price; B2B vs B2C conventions differ.
5. **Not supporting reverse charge / self-assessment as a first-class mechanism** — needs support in
   both the account-mapping layer and the determination layer (both parties' registration status
   matter, not just the product).
6. **Withholding tax modeled as "just another tax code."** It's calculated on payment not invoice,
   deducted from what you pay a vendor rather than added to what a customer pays you, and posts to a
   liability account for a different party.
7. **Rounding rules assumed uniform.** Line-level vs document-level rounding give different totals
   by design; jurisdictions differ on which is mandated.
8. **Exemptions/zero-rating without a structured reason code.** E-invoicing standards (Peppol's
   VATEX code list) require a machine-readable legal justification whenever 0%/no tax is charged.
9. **Process-level**: failing to involve someone tax-literate in implementation, triggering tax
   calculation from the wrong point in the transaction lifecycle, product taxability classifications
   set once at go-live and never revisited.
   Source: [Baker Tilly – Common tax pitfalls when implementing an ERP system](https://www.bakertilly.com/insights/common-tax-pitfalls-when-implementing-an-erp-syste).

---

### One structural note

Every system reviewed determines tax **synchronously, in the same transaction as the document being
posted** — never as an async/event-driven side effect. This lines up with this project's own rule
that an event may not enforce an invariant, and that one command is one transaction — independent
confirmation those rules are aligned with how this domain is actually built elsewhere.
