# Research: Bangladesh VAT law, as it applies to this business

Raw research output, 2026-09-21. Feeds `docs/core/research/vat-tax-architecture.md`'s synthesis and
decision. Primary source used throughout: the VAT and Supplementary Duty Act 2012 (Act No. 47 of
2012), fetched and text-extracted directly from NBR's own hosted PDF
(nbr.gov.bd/uploads/acts/18.pdf — NBR's "unofficial English translation," originally typeset 2013,
so it faithfully reflects the Act's original structure/mechanisms but not every rate/threshold
amendment made since). Secondary sources (tax advisory firms, chartered-accountancy commentary) were
used only to update rates/thresholds/current-year detail and were cross-checked against each other;
disagreements between sources are stated explicitly rather than silently resolved.

**Methodological note on currency**: Bangladesh amends VAT law two ways — (a) annual Finance Act
(effective 1 July, current fiscal year), and (b) mid-year ordinances/SROs (e.g. a January 2025
interim-government ordinance that cut the registration threshold outside the normal budget cycle).
Anything marked ⚠️ TIME-SENSITIVE should be re-verified at implementation time against nbr.gov.bd,
vat.gov.bd, and the current year's Finance Act before being used even as a configurable default.

---

## 1. Legal framework basics

**Governing law**: The Value Added Tax and Supplementary Duty Act, 2012 (Act No. 47 of 2012),
passed November 2012, replacing the VAT Act 1991. Full text: [nbr.gov.bd/uploads/acts/18.pdf](https://nbr.gov.bd/uploads/acts/18.pdf).

**Standard rate**: 15%, set by §15(3) of the Act itself: *"Unless otherwise provided in this Act,
the rate of VAT, in relation to taxable import or taxable supply, shall be 15 (fifteen) percent."*
Stable since 2012, confirmed current by every source checked ([Kintsugi 2026 guide](https://trykintsugi.com/sales-tax-guides/apac/bangladesh), [PwC](https://taxsummaries.pwc.com/bangladesh/corporate/other-taxes), [taxpertbd FY2026-27 chart](https://taxpertbd.com/vat-rates-chart-fy2026-27/)).

**Reduced / "truncated" rates**: A separate "truncated base" mechanism for named goods/services in
the Third Schedule of the Act (added by later amendment; absent from the original 2013 text
extracted — confirmed by grep for "Third Schedule"/"truncat"). Observed reduced rates: 1.5%, 2%,
2.4%, 4.5%, 5%, 7.5%, 10% depending on sector ([taxpertbd VAT Rates Chart](https://taxpertbd.com/vat-rates-chart-fy2025-26/)).
Key mechanic: *"the new VAT law does not allow input tax credit for those firms which are
producing/supplying items listed in Schedule 3"* ([The Financial Express](https://thefinancialexpress.com.bd/views/the-new-vat-act-a-compromise-outcome-i-1568560686)) — truncated-rate is
a presumptive substitute for the full credit-offset mechanism, not a discount on top of it.

**Relevant to a dairy distributor — the "trader" rate**: Multiple sources describe a specific
reduced VAT rate of **5% for traders/wholesalers**, applied on **full sale value** (not margin), for
businesses that buy and resell rather than manufacture ([corporatepracticebd.com](https://www.corporatepracticebd.com/2025/05/what-are-retail-or-wholesale-and-trade.html)).
⚠️ TIME-SENSITIVE / UNCONFIRMED AT PRIMARY-SOURCE LEVEL — could not pin down the precise current
SRO/HS-code citation. Confirm the exact Third Schedule line item directly against nbr.gov.bd before
encoding, since "trading" vs "manufacturing" classification for a business that does light
processing needs a tax advisor's judgment.

**Sector-specific dairy/agriculture treatment**: Two independent legal routes:
1. **First Schedule, Item 5** (confirmed by direct extraction): *"A supply of unprocessed
   agricultural, horticultural, or piscicultural products if the supplier is the producer of the
   goods"* — exempt.
2. A separate, HS-code-based "**prescribed basic food items**" exemption list (First Schedule Item
   1, fleshed out by SRO) that secondary sources describe as covering fresh milk and cream (not
   concentrated or sweetened, HS 0401) regardless of who sells it ([jasimrasel.com FY2024-25 exempt list](https://www.jasimrasel.com/vat-exempted-goods-services-fy-2024-25/), [taxpertbd FY2025-26 exempt list](https://taxpertbd.com/vat-exempted-goods-and-services-fy-2025-26/)).

⚠️ TIME-SENSITIVE — this SRO-based food list is amended periodically; could not fetch the current
SRO text directly, only secondary summaries.

**Supplementary Duty (SD)**: A separate excise-like duty (Chapter Seven, §§55–62) on specific goods
(soft drinks, tobacco, alcohol) with exact HS codes and rates in the Second Schedule (extracted
directly — rates as high as 350% for certain soft-drink inputs, 250% for malt beer). Not relevant to
core dairy product unless the business also distributes SD-liable goods.

---

## 2. VAT registration threshold

**Legal mechanism** (confirmed from primary Act text, §4 and §10): the Act does not hardcode the
threshold figures — it defines the mechanism only:
- §4(1): registration required once turnover exceeds the registration threshold.
- §10(1): enlistment (Turnover Tax) required once turnover exceeds the enlistment threshold but not
  the registration threshold.

The Taka figures are set by separate SRO, which is why they change and why sources disagree:

- **Historical (pre-Jan 2025)**: registration threshold BDT 30 million/year; enlistment band BDT
  5–30 million, at 4% ([DFDL](https://www.dfdl.com/insights/legal-and-tax-updates/bangladesh-updates-on-amendments-to-the-vat-law/)).
- **9 January 2025**: interim government ordinance lowered both — registration above **BDT 5
  million**; enlistment band **BDT 3–5 million** ([DFDL](https://www.dfdl.com/insights/legal-and-tax-updates/bangladesh-updates-on-amendments-to-the-vat-law/), corroborated by [rakibhassan.eu 2026 NBR guide](https://rakibhassan.eu/turnover-tax-vs-vat-in-bangladesh-2026-nbr-guide/)).
- **Current NBR compliance guide** (fetched directly): below 30 lakh (3M) = no VAT obligation; 30–50
  lakh (3M–5M) = 3% Turnover Tax; above 50 lakh (5M) = 15% VAT registration.
- **NBR's own VAT FAQ page still shows an older 8M/3M figure** — two NBR-hosted pages currently
  disagree, which is itself the strongest evidence this number must be live-editable config, never a
  compile-time constant.
- ⚠️ **Turnover Tax rate is also in flux**: original 2012 §63(1) text says 3%; most 2025-26
  commentary says 4%; Finance Act 2026 reportedly replaces §63(1) again (effective 1 July 2026) to
  let government fix a sector-specific flat Taka amount by gazette, capped at BDT 200,000,
  defaulting to 4% until notified ([rakibhassan.eu](https://rakibhassan.eu/turnover-tax-vs-vat-in-bangladesh-2026-nbr-guide/), [taxvatpoint.com](https://www.taxvatpoint.com/vat-act-2012-updated-till-finance-act-2026/)). Unresolved from
  open sources — needs direct SRO confirmation.

**Individual farmers selling raw milk**: essentially never inside the VAT net — not because of a
turnover-threshold carve-out, but because the supply itself is statutorily exempt (First Schedule
Item 5). Registration thresholds are about *taxable* turnover; raw-milk sales generally don't count
toward it in the first place.

**Turnover Tax mechanics** (primary §63 + secondary corroboration): flat percentage (or, per Finance
Act 2026, potentially a fixed Taka amount) on gross turnover, filed via a separate "Turnover Tax
Certificate," **no input tax credit at all for either the enlisted seller or their buyer**. A
supplier who is "enlisted" (not "registered") is a *third* status, distinct from both fully
registered/BIN-holding and wholly unregistered — their invoices are valid business documents but
carry zero VAT and zero input-credit potential for the buyer.

---

## 3. Mushak forms

| Form | Purpose | Basis |
|---|---|---|
| **Mushak 6.3** | Standard tax invoice, issued by every registered supplier at time of supply | Act §51 + Rule 40(1) of VAT & SD Rules 2016 |
| **Mushak 6.4** | Contractual/manufacturing-transfer output invoice | secondary sources |
| **Mushak 6.5** | Inter-branch goods transfer document | secondary sources; Act §5(4) itself says inter-branch movement within the *same* registration isn't even a "supply" — 6.5 appears to be for separately-registered branches |
| **Mushak 6.6** | VDS (withholding) certificate | secondary sources, ties to Act §49/§53 "combined tax invoice and withholding certificate" |
| **Mushak 6.9** | Turnover Tax invoice (enlisted, not registered, sellers) | secondary sources |
| **Mushak 9.1** | Monthly VAT return | Act §64 (filing deadline: within 15 days after tax period ends, confirmed directly in the Act text) |

**Tax invoice content requirements** — §51(1), extracted directly:

> *"Every registered supplier shall, at the date when VAT becomes payable on the taxable supply,
> issue, on or before such date, a **serially numbered** tax invoice containing the following
> information, namely: (a) the date and time of issue of the invoice; (b) the name, address and
> business identification number of the supplier; (c) the name, address and business identification
> number of the buyer if the value of the supply is more than Taka 25,000; (d) a description and
> quantity of the goods supplied, and the actual time and date of such supply; (e) the value of the
> supply (exclusive of VAT); (f) the VAT-rate applicable to the supply; (g) the amount of payable
> VAT; (h) the summation of the price of supply and the payable VAT; and (i) any other information
> prescribed by the Board."*

And critically, **§51(2)**: *"No input tax credit shall be admissible against a tax invoice if the
information specified in clause (c) [buyer's BIN, for supplies over Tk 25,000] is not included in
such invoice."*

**Sequential/gapless numbering**: **Yes, a direct statutory requirement.** §51(1) uses the words
"serially numbered tax invoice" — not a best practice. Credit/debit notes carry the identical
requirement (§52(1)(a)). A VAT invoice number with a gap is a compliance defect in Bangladesh, the
same discipline this project's ledgers already apply to journal entries.

---

## 4. Input VAT credit / rebate mechanism

**Act §46 (Input tax credit)**, extracted directly:

- §46(1): a registered person gets input credit against VAT on a taxable supply/import, if it was
  in the course of their economic activity for a taxable supply, and they paid or are liable to pay
  the consideration.
- §46(2): **no** input credit if the supply's value exceeds Tk 100,000 **and** any part of the
  consideration was paid in cash rather than through a banking channel.
- §46(3): blanket exclusions regardless of documentation — passenger vehicles (narrow exceptions),
  entertainment, club memberships, "transportation services," goods under special SD schemes.
- §46(4): to support a credit claim, the registered person must hold: (a) for imports — a Bill of
  Entry bearing the importer's BIN; (b) for domestic supplies — "a tax invoice issued by the
  supplier"; (c) if a withholding entity — "a combined tax invoice and withholding certificate."
- §46(6): claim must be made in the tax period VAT was paid, or within the next two tax periods —
  otherwise time-barred.

**Does the existing `VAT_REQUIRES_SUPPLIER_BIN` refusal match the law?** Mostly yes, reached in two
steps: (1) §46(4)(b) requires "a tax invoice issued by the supplier" to support any credit claim,
and (2) §51 defines what a valid tax invoice is, requiring the supplier's own BIN unconditionally
(§51(1)(b)), with §51(2) explicitly voiding credit if it's missing. A person with no BIN cannot, by
definition, issue a document satisfying §51 — so refusing input credit when the supplier has no BIN
is the legally correct default for ordinary taxable purchases. Reinforcing signal from §49(2)
(withholding chapter, extracted directly): *"If a supplier is not registered or enlisted, and if a
combined tax invoice and withholding certificate is not issued, the withholding entity shall not
receive any supply from such supplier and shall pay no price against such supply to the supplier"* —
the law's posture toward an unregistered counterparty (at least in the withholding context) is
"don't transact this way," not "self-assess on their behalf."

**Nuance worth accounting for**: a missing-BIN block is the right behavior for a *taxable* purchase
from an unregistered supplier, but the *wrong reason* for why raw milk from a farmer never carries
VAT. Under First Schedule Item 5, an unprocessed-produce sale by its producer is a statutorily
exempt supply — there is no VAT to credit in the first place, regardless of BIN status. If a farmer
somehow did have a BIN, they still wouldn't charge VAT on raw milk, because the supply itself is
exempt. This converges on the same UI outcome (no VAT posted) but the domain reason differs, and it
matters for (a) showing the user *why* a line has no VAT, (b) the edge case of a *registered* seller
(e.g. a milk-collection cooperative with a BIN) selling raw milk — correct behavior is still
"exempt, don't charge VAT" even with a BIN present, which a pure BIN-presence gate would get wrong.

**Unregistered-supplier purchases generally**: one secondary source (Oracle Cloud documentation, not
NBR primary) asserted a VAT-registered buyer must "self-assess" VAT on purchases from unregistered
vendors, reverse-charge-style ([Oracle docs](https://docs.oracle.com/en/cloud/saas/financials/26a/fauap/value-added-tax-on-purchases-for-bangladesh.html)). Could **not** corroborate against the primary Act
text — the Act's actual reverse-charge provision (§20) is scoped specifically to *imported
services*, not domestic unregistered-supplier purchases, and §49(2) points the other direction.
Treat the Oracle claim as unconfirmed/likely imprecise.

---

## 5. VAT Deducted at Source (VDS) / withholding VAT

**Real, and a distinct mechanism from input-credit rules.** Act §49 and §50, extracted directly:

> **§49(1)**: *"if a supplier other than a withholding entity makes a supply, which is not exempted
> or zero-rated, to a withholding entity of a value of more than Taka 10 (ten) thousand under an
> agreement, tender or work order, the withholding entity shall withhold, at source, not more than
> one-third of the tax-fraction of that supply from the consideration payable to the supplier."*
>
> **§49(2)**: (quoted in §4 above)
>
> **§49(3)-(4)**: the withholding entity must remit the withheld amount and is **jointly and
> severally liable** with the supplier for it reaching the Treasury.
>
> **§50**: the supplier can make a "decreasing adjustment" (reclaim the withheld amount from their
> own liability) in the period paid or within 6 months after — only if they issued the combined
> tax-invoice-and-withholding-certificate.

**Scope**: legal basis §49, detailed rules under VAT & SD Rules 2016, refreshed annually by SRO —
current instrument identified as **SRO No. 182-Law/2025/310-VAT, dated 27 May 2025**, covering **44
specified service categories** ([rakibhassan.eu](https://rakibhassan.eu/vat-deduction-at-source-bangladesh/), [CA Ripon rate chart](https://www.caripon.com/vat-deduction-rate-2025-26-in-bangladesh/)). Threshold: doesn't apply below
Tk 10,000/invoice. Rates vary by category (commonly cited 15% if provider is an individual, 7.5% if
a company, for advisory/professional services) — statutory cap is "not more than one-third of the
tax-fraction"; treat any flat percentage as illustrative, not universal. ⚠️ TIME-SENSITIVE — SRO
reissued/amended roughly annually.

**Interaction with invoice/payment systems**: VDS triggers **at payment, not at invoice
recognition** — *"VDS is triggered at the payment stage, and even if you have already recorded the
supplier's invoice as payable, you are not required to deduct VAT until you actually make the
payment"* ([rakibhassan.eu](https://rakibhassan.eu/vat-deduction-at-source-bangladesh/)). A VDS-aware design point sits at the payment/disbursement
step, not at bill/invoice creation — withheld amount reduces cash paid, creates a separate
remittance liability. §49(1) explicitly excludes "exempted or zero-rated" supplies from
withholding — not relevant to milk procurement itself, only to taxable-services purchasing.

---

## 6. EFD/POS integration mandate

**Real and expanding, phased rollout, not yet universal.**

- EFD (Electronic Fiscal Device) / SDC (Sales Data Controller) replaces the older ECR/POS regime.
  Businesses may use their own NBR-approved POS software with an SDC component maintaining a live
  connection to NBR's **EFDMS** ([The Daily Star](https://www.thedailystar.net/business/economy/news/electronic-fiscal-device-60000-be-installed-dhaka-ctg-fy-3400661); [UNB](https://unb.com.bd/category/Special/nbr-rolling-out-e-fiscal-devices-to-check-vat-evasion/4500)).
- Original mandate (NBR order, June 2019): compulsory across **25 sectors**, including *"general
  stores/super shops, large and medium businesses (retail and wholesale)"*, hotels, restaurants,
  sweet shops, clothing stores, malls, department stores, gold/silver traders. Later expansion added
  cinema halls, decorators/caterers, garages/workshops, advertising agencies, printing, courier
  services, health clubs, coaching centres, social/sports clubs, laundries, security services — one
  source describes this as **27 sectors** total.
- Rollout scale: 60,000 EFDs deployed in Dhaka/Chattogram within the referenced fiscal year, stated
  ambition ~300,000 nationwide over five years — an explicitly multi-year, still-in-progress
  rollout.
- Most recent expansion found: March 2025 — mandatory EFD/SDC at VAT-eligible hotels/restaurants on
  national highways.
- **Relevance to a dairy distributor**: named sectors are overwhelmingly retail-facing; "large and
  medium wholesale" is named generally, so a sizeable distributor could plausibly fall in scope
  eventually, but no source confirms dairy distribution/wholesale-of-food has been specifically
  designated yet. ⚠️ TIME-SENSITIVE and sector-specific.
- Parallel digitization: NBR's VAT Online Project built **IVAS**, since merged with iBAS++ and
  rebranded the **eVAT System**; online VAT return submission became mandatory from **July 2026**;
  a further deadline of **March 2026** was set for uploading past paper returns. This is the system
  a future Mushak 9.1 return filing would eventually need to interface with or produce
  compatible data for.

---

## 7. Zero-rating vs exemption vs out-of-scope

**Exempt** (Act §26, extracted directly): *"Notwithstanding anything contained in this Act, the
following supplies shall be exempted from VAT, namely: (a) any supply or import specified in the
first schedule; or (b) any supply relating to a right or option to receive an exempted supply."*
Mechanically: no VAT charged, **and no input tax credit** for the seller on costs of making that
supply (§47's partial-credit apportionment exists for a business making both exempt and taxable
supplies). Irrecoverable input VAT becomes a real business cost.

**Zero-rated** (Act §21-24, extracted directly): §21(1) covers §22 (land outside Bangladesh), §23
(exports), §24 (zero-rated services, largely export-of-services/international transport).
Mechanically: VAT charged at literal 0%, **but** the supplier retains full input-credit entitlement.
Critically, §21(2): *"If a supply is both exempted and zero-rated, it shall be treated as zero-rated
and not exempted"* — zero-rating wins on overlap.

**Out-of-scope**: not a defined term in the Act — practitioner's shorthand for supplies outside the
Act's charging provisions entirely (not an "economic activity" under §2(6), which excludes e.g. an
employee's service to their employer, non-commercial hobby activity, certain non-commercial
government activities). Functionally identical accounting effect to exempt (no VAT, no credit), but
legally distinct: exempt means "this would be taxable, but the law carves it out"; out-of-scope
means "this was never captured by the VAT charge in the first place."

**Applied to a dairy distributor's product mix**:
- **Raw/fresh milk (unprocessed, HS 0401-type)**: **exempt**, via two stacking routes — First
  Schedule Item 5 if the immediate seller is the producer, and the separate "prescribed basic food
  items" HS-code list (goods-based, not seller-based) which plausibly keeps milk exempt even as it
  moves through a collector/distributor, as long as it stays unprocessed/unsweetened/unconcentrated.
  ⚠️ A specific packaging-size caveat (2.5kg retail container threshold) came only from one secondary
  source — confirm against the current SRO text.
- **Processed dairy (ghee, butter, cheese, powdered/condensed milk, UHT, flavored milk — HS
  0402-0406)**: falls outside the fresh-milk exemption by HS classification. **No confirmed
  exemption or reduced-rate SRO citation found** — safe default assumption is standard-rated (15%)
  unless/until a specific SRO for dairy manufacturing/processing is confirmed. **This is the single
  most important "verify before assuming" item for the actual product catalog.**
- **Distribution/trading of already-processed, VAT-liable goods bought from a registered
  manufacturer**: ordinary taxable supply chain — output VAT on resale, input VAT credited on
  purchase (subject to §46 conditions), or possibly the 5% "trader" truncated rate flagged in §1
  (unconfirmed at primary-source level).
- **Exports** (if ever relevant): zero-rated per §23, full input credit preserved.

---

## 8. Practical guidance for a small/informal-supply-chain business

**The legally sound default is not "exempt because no invoice exists" — it's "exempt because the
supply itself is a statutorily exempt category."** Raw milk bought directly from an individual
farmer is exempt under First Schedule Item 5 regardless of whether the farmer ever gets a BIN — this
is the intended, formal legal treatment for exactly this transaction pattern. No Mushak 6.3 is
expected, required, or even possible from an individual farmer, and none should be demanded — the
purchase can simply be documented internally (a purchase voucher/goods-receipt note) without any
pretense of a tax invoice.

**What changes once the farmer is instead a middleman/collector/cooperative**: if milk is bought not
from the producer directly but from a village collector or cooperative reselling milk they bought
from many farmers, First Schedule Item 5's "if the supplier is the producer" condition may no longer
apply. Whether the sale stays exempt then likely rests on the second exemption route (goods-based,
not seller-based) — this is exactly the kind of seller-role distinction worth confirming directly
with a Bangladeshi tax advisor or the current SRO text rather than assuming from secondary sources.

**Realistic small-business practice**: for operators genuinely below thresholds, there is no VAT
registration expectation at all — one Daily Star piece on SME tax burden notes full VAT compliance
is *"practically inaccessible to the typical small trader operating with minimal staff"*
([Daily Star](https://www.thedailystar.net/business/economy/news/simpler-tax-rules-can-transform-our-smes-4058606)) — the Turnover Tax tier exists as a deliberate,
government-acknowledged simplification for growing-but-still-small businesses. For a mid-size
registered distributor: farmer/producer milk purchases carry no VAT and no invoice-BIN requirement
at all (exempt supply, full stop); purchases from registered suppliers follow the normal
tax-invoice-and-credit chain, with VDS potentially applying on specific service categories at
payment time; once/if the business itself processes milk into a taxable product or resells taxable
goods, output VAT obligations kick in on those specific product lines. There is no separate formal
"presumptive scheme for buying from informal suppliers" beyond the exemption mechanism itself —
Bangladesh's law achieves the same practical effect through ordinary exemption law.

---

## Summary of items flagged ⚠️ TIME-SENSITIVE / needs direct re-verification

1. Exact current registration threshold (NBR's own two pages disagree — 8M/3M vs 5M/3M) and
   enlistment threshold.
2. Turnover Tax rate — statute says 3%, most 2025-26 commentary says 4%, Finance Act 2026 reportedly
   moves to a sector-specific fixed Taka amount. Genuinely unresolved from open sources.
3. Current First Schedule/SRO text for "prescribed basic food items" — confirm fresh milk's exact
   HS-code exemption wording and any packaging-size condition.
4. VAT treatment/rate of processed dairy goods specifically — no confirmed exemption or reduced-rate
   citation found; likely standard 15% by default but unconfirmed.
5. The "5% trader/wholesaler" truncated rate — real per multiple secondary sources, exact current
   SRO/HS-code citation not confirmed at primary-source level.
6. VDS 44-category list and current rates (SRO No. 182-Law/2025/310-VAT) — reissued close to
   annually.
7. EFD/SDC sector-mandate list — actively expanding; whether/when it reaches wholesale dairy
   distribution specifically is not yet confirmed either way.
8. Whether the "self-assessed VAT on unregistered-supplier purchases" claim (found only in a
   non-NBR secondary source) has any real basis — could not corroborate against the primary Act
   text; lean toward it being imprecise, but flagged as unresolved rather than confidently denied.

All primary-source Act quotations above were extracted directly from the official NBR-hosted PDF
(nbr.gov.bd/uploads/acts/18.pdf) rather than a secondary paraphrase — section numbers and quoted
wording can be treated as verified against that document. That PDF is NBR's own "unofficial English
translation," last visibly typeset 2013, so it captures the Act's original structure/mechanisms
faithfully but not every rate or threshold amendment since — which is why rates/thresholds
throughout this report are cross-checked against multiple current-year secondary sources rather than
taken from the primary PDF alone.
