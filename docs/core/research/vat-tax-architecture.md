# VAT/tax architecture — research and decision

**Status:** research complete, architectural decision recorded below. **Deferred to v2/backlog** —
confirmed by the owner 2026-09-21: not being built now, this business isn't charging VAT in V1.
Nothing implemented. When this is picked up later, re-check the ⚠️ time-sensitive figures in the
Bangladesh reference doc before building anything — they will likely be stale by then.
**Date:** 2026-09-21.

This document exists to answer three questions the owner asked directly:

1. How does VAT/tax actually work — in purchasing, in selling, in accounting?
2. Does this deserve its own module, given how complex it looks?
3. How do we make it fully admin-configurable — "set it to zero when there's no VAT," without a
   developer touching code every time a rate or rule changes?

Two deep research passes fed this: one on how mature ERPs (SAP, Oracle Fusion, NetSuite, Dynamics
365, Odoo, ERPNext) architect tax internally, one on Bangladesh's actual VAT law (the VAT and
Supplementary Duty Act 2012, NBR's own guidance, Mushak forms, VDS, EFD mandates). Full source
lists are at the bottom. Anything below marked ⚠️ is time-sensitive — Bangladesh's VAT rates and
thresholds change by Finance Act every year and sometimes by mid-year ordinance, so nothing here
should be typed into code as a hardcoded number. That is in fact the whole point of this document.

---

## 1. How VAT actually works, in plain terms

VAT (Value Added Tax) is a tax on the *value added* at each step of a supply chain, collected in
stages but ultimately paid by the final consumer. The mechanism that makes this work:

- When a VAT-registered business **sells** something, it charges VAT on top of the price and
  collects it from the buyer. This is **output VAT** — money the business owes the government.
- When that same business **buys** something (materials, goods for resale, services) from another
  VAT-registered business, it pays VAT on that purchase too. This is **input VAT** — but critically,
  a registered business can usually **claim it back** (a "credit" or "rebate") against what it owes
  in output VAT. This is the "value added" idea: you're only ever really taxed on the difference
  between what you sold something for and what you paid to acquire/produce it.
- Each tax period (monthly, in Bangladesh), the business files a return: output VAT collected minus
  input VAT paid = what's actually remitted to the government (or refunded, if input exceeded
  output that month).

That's the mechanism when everyone involved is registered. Three things complicate it, and all
three are directly relevant to this business:

- **Not everyone is registered.** A small business below a turnover threshold doesn't have to
  register at all. An individual farmer selling raw milk almost certainly isn't registered and
  never will be. Buying from someone unregistered means there's no VAT to claim back — they can't
  legally issue a document that would let you claim it, because claiming input credit requires a
  proper tax invoice from a *registered* seller.
- **Not everything is taxed the same way.** Some goods are **exempt** (no VAT charged, but also no
  credit for the seller — the tax on their own inputs becomes a real cost they eat). Some are
  **zero-rated** (0% VAT charged, but the seller *can* still claim input credit — this is different
  from exempt even though the sticker price effect looks the same, and it's usually reserved for
  exports). Some things are simply **outside the VAT system entirely** — never taxable in the first
  place.
- **Rates change.** Governments adjust VAT rates, thresholds, and rules periodically. A system that
  can't apply "the rate that was true on the date this happened" to old documents, while applying a
  new rate going forward, will silently corrupt historical reports the moment a rate changes.

Everything below is really just these four ideas (output/input, registered/unregistered,
exempt/zero-rated/out-of-scope, rate-changes-over-time) turned into a data model.

---

## 2. How real ERPs architect this (synthesis)

Full research: see `references/2026-09-21-erp-tax-architecture.md` for the complete report with all
sources. The headline findings, synthesized:

**A "tax code" is never just a percentage.** Every mature system studied — SAP, Oracle Fusion,
NetSuite, Dynamics 365, Odoo, ERPNext — separates at minimum: the rate itself, the *type* of tax
(VAT/withholding/etc.), a *status* distinct from the rate (standard/reduced/zero/exempt — because
"0%" and "not applicable" have different legal consequences), whether the rate is baked into the
displayed price or added on top, and which account(s) it posts to. Several (SAP, Odoo) explicitly
support a tax posting to *multiple* accounts with different roles, not one FK — this is what makes
reverse-charge and withholding possible later without a schema change.

**Rate changes are always a new dated record, never an edit.** SAP splits validity periods
automatically; Oracle stores effective start/end dates on the rate; Odoo's own documented best
practice is to *archive the old tax and create a new one* rather than edit the rate in place, so
historical invoices keep pointing at the rate that was true when they were posted. This maps
directly onto how this project already treats `occurred_at` and append-only ledgers — the same
discipline, applied to tax rates.

**Tax determination is a lookup, not a rules engine — except at huge scale.** Dynamics 365's
cheapest, most legible pattern: a product carries a "what taxes could ever apply to this item"
classification, a customer/supplier carries a "what taxes could ever apply to this party"
classification, and the applicable tax is the intersection of the two. Weighted rule engines
(Dynamics' own more advanced mode, Oracle's tax rules) exist for genuinely complex multi-jurisdiction
operations, but **Oracle's own documentation recommends businesses avoid rules where possible** and
start with defaults + a short exception list. For a single-country, single-jurisdiction business,
the two-axis lookup is the right level of complexity — a rules engine here would be solving a
problem this business doesn't have.

**Tax is not its own bounded context/module in any of these systems.** This is the direct answer to
question 2. Odoo's `account.tax` model lives inside the `account` (accounting) module, not a
separate "Tax" app — confirmed by reading the actual source. ERPNext's tax logic lives inside its
Accounts module. SAP's tax engine is shared cross-cutting infrastructure invoked by multiple
modules, not a peer domain module with its own lifecycle. The one partial exception, Oracle Fusion
Tax, is packaged separately specifically because Oracle serves thousands of multi-country cloud
tenants simultaneously — a scale problem, not an architecture lesson for a single-tenant,
single-country deployment. Third-party tax engines (Avalara, Vertex) are genuinely separate
services, but every source agrees the trigger for needing one is operating across *many*
jurisdictions with high rule churn — not this business's situation.

**Configurability, concretely.** The pattern every system converges on: (1) a small, fixed set of
computation *behaviors* (percent / fixed amount / price-inclusive-extraction) chosen from a
dropdown — nobody in production lets an admin write a general formula; (2) a small
lookup/exception table for *which* tax code applies, editable as plain data; (3) a dated rate table,
separate from both. All three are ordinary CRUD an admin manages through a UI, no code deploy,
matching exactly what "set it to zero" needs to mean in this design.

**Common mistakes that cause rework later**, cross-checked against advisory firms who get called in
to fix these: rate stored as a mutable field instead of a dated record; "tax code" and "tax account"
treated as the same thing (blocks reverse-charge/split-tax later); no separation between tax status
and rate (breaks reporting the moment a zero-rated item shows up); assuming prices are always
tax-exclusive; treating withholding tax as "just another tax code" when it's calculated on payment
not invoice, deducted from what you pay rather than added to what you charge, and owed to a
different party.

---

## 3. Bangladesh VAT — what actually applies here (synthesis)

Full research: see `references/2026-09-21-bangladesh-vat-law.md` for the complete report, primary
Act citations, and every ⚠️ time-sensitive flag. Headline findings:

**Standard rate is 15%**, set directly by the VAT and Supplementary Duty Act 2012, §15(3). This is
the one number in this whole report that's been stable since 2012 — still low-risk as a *default*,
though it must still live as configurable data, not a literal.

**Raw milk from a farmer is exempt by law, not by convention.** Act, First Schedule, Item 5: *"a
supply of unprocessed agricultural... products if the supplier is the producer of the goods"* is
exempt. This is important: the reason a farmer's milk carries no VAT isn't "they have no invoice" —
it's that the law specifically carves this transaction out. A separate, HS-code-based "prescribed
basic food items" exemption also appears to cover fresh milk regardless of who's selling it, which
would mean the exemption survives even when milk passes through a collector/aggregator rather than
coming straight from the producer (⚠️ the exact current wording of this second exemption needs
confirming against the live SRO text).

**Processed dairy — ghee, butter, cheese, powdered/UHT milk — has no confirmed exemption.** The
research could not find any SRO carving these out. The safe assumption is these default to standard
15% once VAT is ever turned on for this business, pending confirmation from an accountant. This is
the single most consequential open item for the actual product catalog.

**Registration is three-tiered, not binary.** Below ~BDT 30 lakh/year turnover: no VAT involvement
at all. Between roughly 30–50 lakh (⚠️ figures actively disputed even between two NBR-hosted pages —
treat as unconfirmed): **Turnover Tax**, a simplified flat-percentage regime, no input credit either
side, a different invoice form (Mushak 6.9). Above that: full VAT registration (BIN), standard
Mushak 6.3 invoicing, full input-credit chain. "Enlisted under Turnover Tax" and "registered with a
BIN" are legally distinct statuses with different consequences — the current schema's `bin` column
(present/absent) only captures a two-way distinction where the law actually has three.

**A tax invoice must be serially numbered — a legal requirement, not a best practice.** Act §51(1):
*"issue... a serially numbered tax invoice."* This is the exact same discipline this project already
applies to journal entries via gapless sequences. When a Mushak 6.3 invoice document is eventually
built, it should reuse the existing `SequenceService` mechanism, not invent a new one.

**Input credit requires a real tax invoice, which requires the supplier's BIN.** Act §51(2): no
credit if the buyer's BIN is missing from an invoice over Tk 25,000; and structurally, a supplier
with no BIN cannot issue a document that qualifies as a tax invoice at all, so credit can never be
claimed on such a purchase. This confirms the existing `VAT_REQUIRES_SUPPLIER_BIN` guard is the
right behavior for standard-rated purchases from unregistered sellers. But — important nuance — this
is the wrong *reason* for why farmer milk has no VAT. Milk is exempt regardless of BIN status. If a
registered milk cooperative (has a BIN) sold raw milk, it should still be VAT-free, because the
*product* is exempt — a rule that only checks "does the supplier have a BIN" would wrongly try to
charge VAT in that case. The distinction matters once real tax logic gets built: gate on **product
tax classification** first (standard/exempt/zero-rated), and only apply the BIN check on the
standard-rated branch.

**Withholding VAT (VDS) is real and triggers at payment, not invoice.** Certain B2B purchases
require the *buyer* to withhold a portion of VAT and remit it directly, rather than paying the full
invoiced amount to the supplier. This is a genuinely separate mechanism from input credit, and
because it triggers at the moment of payment, it's a `SupplierPaymentService`-level concern when
built, not a `tax_code`-level one. Not relevant to milk purchases (exempt supplies are explicitly
excluded from VDS), but potentially relevant to registered-supplier service purchases later
(packaging, transport, professional services).

**EFD/POS integration mandate exists and is expanding, but hasn't clearly reached wholesale dairy
distribution yet.** NBR requires certain retail-facing sectors to use certified fiscal devices
connected live to its systems. The named sectors are overwhelmingly retail (shops, restaurants) with
"large and medium wholesale" mentioned generally — worth planning for eventually, not urgent now.

---

## 4. Decision: no separate module

**Recommendation: do not build a separate `tax` module.** Keep tax ownership where it already is —
`catalog`, per the module map's own stated design ("product · category · UoM · tax code · price") —
and evolve the existing `tax_code` table when VAT actually needs to be built, rather than promoting
it to a peer module alongside `purchasing`/`sales`/`accounting`.

This matches every real system studied. Tax is a cross-cutting calculation concern that `purchasing`
and `sales` both call into when posting a document — exactly the role `catalog.tax_code` already
plays today (`purchasing` already references it, `sales` will). It has no independent business
process or lifecycle of its own; it only exists to be consulted *during* another module's
transaction. Making it a full module would mean giving it an `api/`, its own aggregates, and
cross-module boundaries to enforce — real cost — for a concept that, in every mature ERP examined,
never gets that treatment except at Oracle-scale multi-tenant complexity this project explicitly
doesn't have (single-tenant, one deployment per business, per `CLAUDE.md`).

The complexity that made this feel like it might need its own module isn't module-boundary
complexity — it's that today's `tax_code` table is too thin to hold what real VAT needs. That's a
schema problem inside `catalog`, not an architecture problem needing a new module.

### What the eventual design should look like, when this actually gets built

Not proposed for implementation now — VAT is off, and several of the numbers above are contested
even between NBR's own pages. This is what a future plan (`docs/core/plans/NN-vat.md`, following
this project's normal plan-first-then-approve process) should account for, informed by everything
above:

- **Split rate from tax code.** Today's `tax_code.rate` is a flat column. It should become a dated
  child table (`tax_rate`: `tax_code_id`, `rate`, `valid_from`, `valid_to`) — a new row per rate
  change, old rows never edited, exactly the append-only discipline this project already applies
  everywhere else. This is what lets "the government changed the rate" be a data operation instead
  of a deploy, and what keeps historical invoices honest when it happens.
- **Add a tax classification distinct from the rate.** `STANDARD` / `EXEMPT` / `ZERO_RATED` /
  `OUT_OF_SCOPE`, because Bangladesh law (and every VAT system) treats these differently: exempt
  loses input credit, zero-rated keeps it, out-of-scope was never a taxable supply at all. Today's
  system effectively only knows "has a tax code" vs. "doesn't" — fine for "VAT is off," not enough
  for when it's on and some products are exempt while others are standard-rated.
- **Determination stays a two-axis lookup, not a rules engine.** Product (or category) carries a
  default tax classification; supplier/customer carries a registration status. The applicable
  treatment is the intersection, exactly as `VAT_REQUIRES_SUPPLIER_BIN` already gates today — just
  generalized so "exempt because the product is exempt" and "blocked because the supplier has no
  BIN for a standard-rated purchase" are two different, correctly-reasoned outcomes instead of one
  bin/no-bin check standing in for both. No weighted matching, no admin-authored formulas — the
  research is consistent that this would be solving a multi-jurisdiction problem this single-country
  business doesn't have.
- **Registration status should eventually be three-valued**, not the current bin-present/absent
  boolean: unregistered, enlisted (Turnover Tax), fully registered (BIN). Not urgent — today's
  two-way check is a reasonable simplification while VAT is off — but worth knowing the real law has
  a third tier before that assumption gets load-bearing.
- **Keep two account roles on a tax code** (input/output) as already built — this is already ahead
  of a flat single-account design, and is the seam that will eventually let reverse-charge or VDS
  post correctly without a schema change, if either is ever needed.
- **Admin configurability = ordinary CRUD on this data, not a generic rules DSL.** "Set VAT to zero"
  should mean: no active tax code assigned to a product, or a tax code whose current dated rate is
  0% under an EXEMPT/OUT_OF_SCOPE classification — plain data changes an admin makes through the
  existing `catalog` API, never a code change. This is already close to true today (the system
  already runs with VAT fully off); the schema changes above extend that same property to cover the
  "VAT is on for some things" case cleanly.
- **A future tax-invoice document, when built, reuses `SequenceService`** for its serial numbering —
  the legal requirement is real, and the mechanism already exists in this codebase.
- **VDS/withholding is a payment-time concern, deferred.** When it's needed, it belongs in
  `SupplierPaymentService`'s posting logic (withheld amount reduces cash paid, creates a separate
  remittance liability), not in `tax_code` itself.

### What NOT to build, even later

- No rules engine, no formula fields, no weighted-match scoring — the research is unanimous that
  even the vendors who sell these recommend against them below serious multi-jurisdiction scale.
- No separate `tax` module/bounded context.
- No generic multi-tenant tax framework — this is a single-tenant, single-country deployment; the
  "admin-configurable" requirement is about not hardcoding *rates*, not about supporting jurisdictions
  this business will never operate in.

---

## 5. Before any of this is built

Several figures in §3 are marked ⚠️ because they're genuinely unresolved from public sources as of
this research — in a few cases, two different NBR-hosted pages disagree with each other. Before any
VAT design becomes a real plan:

1. Confirm the current registration and enlistment thresholds directly with an accountant or the
   current-year Finance Act — NBR's own FAQ page and its compliance-guide page currently show
   different numbers.
2. Confirm the current Turnover Tax rate — the statute says 3%, most current commentary says 4%,
   and a 2026 amendment reportedly changes the mechanism again.
3. Confirm whether processed dairy products (ghee, butter, cheese) have any exemption or reduced
   rate — none was found, but this is the single most consequential unknown for the actual product
   catalog.
4. Confirm the exact current wording of the "prescribed basic food items" exemption that may cover
   fresh milk regardless of seller — relevant to whether the exemption survives once milk passes
   through a collector rather than coming straight from the producing farmer.

None of this blocks continuing other work. VAT stays off, exactly as it is today, until these are
answered and a proper plan is written and approved.

---

## Sources

Full agent research reports with inline citations are summarized above; key primary/official
sources used:

- Bangladesh VAT and Supplementary Duty Act, 2012 — full text, NBR: nbr.gov.bd/uploads/acts/18.pdf
- NBR VAT FAQ — nbr.gov.bd/faq/vat-faq/eng
- NBR VAT Compliance Guide — nbr.gov.bd/taxtypes/vat-compliance-guides/details/6/eng
- Odoo `account.tax` model source — github.com/odoo/odoo (addons/account/models/account_tax.py)
- Oracle Fusion Cloud — Tax Determination documentation
- Microsoft Learn — Dynamics 365 Finance, sales tax group determination logic
- ERPNext/Frappe documentation — Tax Rule, Item Tax Template
- Secondary sources (tax advisory firms, chartered-accountancy commentary) used only to cross-check
  current-year rates/thresholds against each other and against NBR primary text — every place two
  sources disagreed is flagged ⚠️ above rather than silently resolved.
