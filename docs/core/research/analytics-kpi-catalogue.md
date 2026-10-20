# Analytics KPI catalogue - what an owner can ask, and whether the data exists

Status: **research input to core plan 40 (analytics), drafted 2026-10-20.** Not a promise to build every row; the owner picks. Every row says what it needs, so nothing is promised that the books cannot support.

This is the *wishlist with an honest readiness column*. The generated truth, once built, is `docs/core/api/analytics-catalog.md` (produced by a test from the metric registry, like the error and permission catalogs). Where the two disagree, the generated file wins.

## How to read a row

| Column | Meaning |
|---|---|
| **ID** | Stable identifier. Becomes the metric id's documentation key (`SL-014` is `sales.avg_selling_price`). |
| **Slice by** | The dimensions it can be cut by. `T` time (hour, day, week, month, quarter, fiscal period, year, weekday), `P` place (organization, org-unit at any depth, location), `PR` product, `CAT` category / brand, `CU` customer, `CS` customer segment (category, price category, stage, source, district, account manager), `SU` supplier, `SK` supplier kind / category, `US` user who recorded it, `PM` payment method, `AC` GL account / group, `BA` batch, `RS` reason, `ST` status. |
| **Ready** | **R0** computable today from data that already exists (needs only the engine). **R1** needs a small additive change in an existing module (listed in plan 40 section 11). **R2** needs the financial foundations of plans 41 and 43 (operating expenses, cost behaviour, statements, budgets, account determination, open items, returns and credit notes, discounts). **R3** needs a feature the project still defers (VAT, production, payroll/HR, fixed-asset register, multi-currency, bank feeds, quotations). |
| **Pri** | **P1** the owner's first scorecard and the sales / profit / stock / receivables views (plan 40 slices S2-S4). **P2** the second wave. **P3** later or on demand. |

## Conventions every definition relies on

- **Net revenue** = Σ invoice-line totals of the period (the sales invoice is the revenue event), excluding VAT (not enabled), reversals netted. Until returns / credit notes exist (plan 43 X5) it is also the *net-of-returns* figure and is overstated by whatever customers send back - today a return is even booked as an inventory *gain* (study finding 1).
- **COGS** = the moving-weighted-average cost of the stock at the moment of delivery (`delivery_line.unit_cost`, which is what the ledger posts to the COGS account). It is recognised at *delivery*, revenue at *invoice*; a period with deliveries not yet invoiced shows cost before revenue. KPI SL-045 makes that gap visible.
- **Gross profit** = net revenue - COGS. **Operating / net profit** need operating expenses (R2): the default chart has three expense accounts (COGS, inventory loss, depreciation) and no expense document.
- **Active customer** = at least one invoice in the period. **New customer** = first invoice ever in the period (not the CRM `converted_at`, which can lag the first sale).
- **Quantity** is in the product's base unit. Quantities of different units (litres of milk, kg of ghee) are never added together: a total across units is shown per unit, not as one number.
- **Place** = the `location_id` / `org_unit_id` stamped on the document when it was recorded (rule 19). Rolling stamped units up to a *region* uses the structure as it stands today unless the owner asks for the as-recorded view.
- **Period / "today"** = the organization's time zone and the business-day rules in the organization settings (plan 42), not UTC.
- **Ratios are computed after summing.** The margin of a region is its profit over its revenue, never the average of its branches' margins.
- A metric with no rows in a bucket is **empty (null)**, not zero, except additive amounts in a dense time series, which are drawn as zero.

---

## OV - The owner's overview (scorecard tiles; each composes metrics defined below)

| ID | Tile | Built from | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| OV-01 | Revenue: today, week to date, month to date, year to date, each with change vs the comparison period | SL-001 | T, P | R0 | P1 |
| OV-02 | Gross profit and margin %, same periods | PF-002, PF-003 | T, P | R0 | P1 |
| OV-03 | Net profit month to date | PF-017 | T, P | R2 | P1 |
| OV-04 | Cash position now (cash in hand + bank) and 7-day change | FN-021 | P, AC | R0 | P1 |
| OV-05 | Receivables outstanding and the overdue part | FN-025, FN-026 | CU, P | R0 (overdue: R1) | P1 |
| OV-06 | Payables outstanding and due in the next 7 days | PU-014, PU-017 | SU | R0 | P1 |
| OV-07 | Stock value, and the value expiring within 7 days | IN-001, IN-015 | P, PR | R0 | P1 |
| OV-08 | Orders: confirmed, due today, late | SL-038, SL-040 | P | R0 | P1 |
| OV-09 | Active and new customers this month | CU-001, CU-002 | P | R0 | P1 |
| OV-10 | Top 5 products, branches, customers by revenue | PR-001, BR-001, CU-011 | - | R0 | P1 |
| OV-11 | Expenses today and month to date, against budget | FN-001, FN-032 | AC, P | R2 | P2 |
| OV-12 | Insights and alerts feed ("what changed and why") | AN-* | - | R0 | P2 |
| OV-13 | Branch league table: revenue, margin, growth, rank | BR-001 | P | R0 | P1 |
| OV-14 | Target attainment and pace to target | BU-001, BU-002 | P | R0 | P2 |
| OV-15 | Data-health indicator | DQ-015 | - | R0 | P2 |
| OV-16 | Tomorrow: deliveries due and demand by product | OP-010 | P, PR | R0 | P2 |
| OV-17 | Cash forecast, next 4 weeks | AN-014 | - | R1 | P3 |

## SL - Sales: revenue, volume, price, service

| ID | KPI | Definition / formula | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| SL-001 | Net sales revenue | Σ invoice line totals | T, P, PR, CAT, CU, CS, US, PM | R0 | P1 |
| SL-002 | Gross sales (before discounts) | Σ quantity × list price | T, P, PR | R2 (discounts, plan 43 X6) | P3 |
| SL-003 | Discounts given, discount % | Σ discount / gross sales | T, P, PR, CU, US | R2 (plan 43 X6) | P2 |
| SL-004 | Returns and credit notes, return rate | Σ credit notes / revenue | T, P, PR, CU | R2 (plan 43 X5) | P2 |
| SL-005 | Net revenue after returns | SL-001 - SL-004 (equals SL-001 until returns exist) | T, P, PR | R2 (plan 43 X5) | P2 |
| SL-006 | Orders booked, value | Σ ordered qty × order price, by order date | T, P, PR, CU | R0 | P1 |
| SL-007 | Orders booked, count | count of sales orders by order date | T, P, CU, US | R0 | P1 |
| SL-008 | Delivered value | Σ delivered qty × order-line price | T, P, PR, CU | R0 | P2 |
| SL-009 | Invoices issued, count | count of sales invoices | T, P, CU, US | R0 | P1 |
| SL-010 | Quantity sold | Σ invoiced quantity, base unit, per unit | T, P, PR, CAT, CU | R0 | P1 |
| SL-011 | Average order value (AOV) | revenue / invoices | T, P, CU, CS, US | R0 | P1 |
| SL-012 | Lines per invoice | invoice lines / invoices | T, P, US | R0 | P2 |
| SL-013 | Average quantity per line | quantity / lines, per unit | T, P, PR | R0 | P3 |
| SL-014 | Average selling price (ASP) | revenue / quantity, per product and unit | T, P, PR, CU, CS | R0 | P1 |
| SL-015 | ASP by customer price category | SL-014 grouped by `price_category` (BULK / RETAIL) | T, PR, CS | R0 | P2 |
| SL-016 | Price realisation vs list | ASP / list price at the time | T, PR, CU | R1 (list price has no history) | P2 |
| SL-017 | Price dispersion | spread of unit prices for one product in a period | T, PR, P | R0 | P3 |
| SL-018 | Average revenue per customer (ARPC) | revenue / active customers | T, P, CS | R0 | P1 |
| SL-019 | Average revenue per day | revenue / days in period (calendar or business days) | T, P | R0 | P1 |
| SL-020 | Revenue per location / org unit | SL-001 grouped by place | T, P | R0 | P1 |
| SL-021 | Revenue per recording user | SL-001 grouped by the user who recorded the invoice | T, US | R0 | P2 |
| SL-022 | Revenue growth % | (current - comparison) / comparison | T, P, PR, CU | R0 | P1 |
| SL-023 | Like-for-like growth | growth over locations trading in both periods | T, P | R0 | P2 |
| SL-024 | Run-rate and month-end projection | month to date / elapsed days × days in month | T, P | R0 | P1 |
| SL-025 | Revenue by weekday and by hour (heat map) | SL-001 by weekday × hour in the org time zone | T, P | R0 | P2 |
| SL-026 | Transactions per hour (counter throughput) | invoices / hour | T, P, US | R0 | P2 |
| SL-027 | Paid vs unpaid mix of the period's revenue | invoiced revenue by payment status today | T, P | R0 | P2 |
| SL-028 | Cash sales vs credit sales | revenue settled at the time of sale vs left open | T, P | R1 (needs a sale-channel marker) | P2 |
| SL-029 | Counter (quick) sales vs order-based sales | revenue by sale channel | T, P | R1 | P2 |
| SL-030 | Standing-order revenue share | revenue from orders generated by recurring templates | T, P, CU | R0 | P2 |
| SL-031 | Revenue by customer segment | SL-001 by category / price category / stage / source / account manager | T, CS | R0 | P1 |
| SL-032 | Revenue by district / city | SL-001 by the customer's or the location's district | T, CS, P | R0 | P2 |
| SL-033 | Seasonality indices | month, weekday and festival indices vs the average | T, PR, P | R0 | P3 |
| SL-034 | Event-window uplift | revenue in an owner-defined event window (Eid, Ramadan, campaign) vs a baseline | T, PR, P | R0 | P2 |
| SL-035 | Trend (7 / 28 / 90-day moving average, slope) | rolling average and fitted slope of SL-001 | T, P, PR | R0 | P2 |
| SL-036 | Sales forecast, next 7 / 30 days | seasonal projection with an error band | T, P, PR | R0 | P3 |
| SL-037 | Contribution to growth | which branch / product / customer explains the change in revenue | T, P, PR, CU | R0 | P1 |
| SL-038 | Order backlog | confirmed, not yet delivered: value and count | T, P, CU, PR | R0 | P1 |
| SL-039 | Order-to-delivery lead time | delivery date - order date | T, P, CU | R0 | P2 |
| SL-040 | On-time delivery % | deliveries on or before the scheduled date / deliveries with a date | T, P, CU | R0 | P1 |
| SL-041 | In-full % | delivered quantity / ordered quantity when the order closes | T, P, CU, PR | R0 | P2 |
| SL-042 | OTIF % | on time and in full / orders | T, P, CU | R0 | P2 |
| SL-043 | Fill rate (units) | delivered units / ordered units | T, P, PR | R0 | P2 |
| SL-044 | Delivery-to-invoice lag | invoice date - delivery date | T, P, CU | R0 | P2 |
| SL-045 | Unbilled deliveries | cost and sale value of goods delivered and not yet invoiced | T, P, CU | R0 | P1 |
| SL-046 | Delivery reversal rate | reversed deliveries / deliveries | T, P, US | R0 | P2 |
| SL-047 | Short-closed orders | orders closed with delivered < ordered: count and value | T, P, CU | R0 | P3 |
| SL-048 | Quote to order conversion | orders / quotations | T, CU | R3 (no quotations) | P3 |
| SL-049 | Order-size distribution | histogram of order values | T, P, CS | R0 | P3 |
| SL-050 | Revenue per square metre / per staff member | revenue / location area or headcount | T, P | R1 (location attributes) | P3 |

## PF - Profit and margin

| ID | KPI | Definition / formula | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| PF-001 | Cost of goods sold | Σ delivery cost (equals the GL COGS account) | T, P, PR, CAT, CU | R0 | P1 |
| PF-002 | Gross profit | SL-001 - PF-001 | T, P, PR, CAT, CU, CS, US | R0 | P1 |
| PF-003 | Gross margin % | PF-002 / SL-001 | T, P, PR, CAT, CU | R0 | P1 |
| PF-004 | Gross profit per unit | PF-002 / quantity, per unit | T, PR, P | R0 | P1 |
| PF-005 | Markup % | PF-002 / PF-001 | T, PR | R0 | P2 |
| PF-006 | Profit mix vs revenue mix | share of profit - share of revenue, per product / customer / branch | PR, CU, P | R0 | P2 |
| PF-007 | Loss-making and low-margin sales | invoice lines sold below cost or below a target margin | T, P, PR, CU, US | R0 | P1 |
| PF-008 | Margin erosion | change of margin % split into price, cost and mix effects | T, PR, P | R0 | P1 |
| PF-009 | Price-volume-mix bridge (revenue and profit) | waterfall: what moved profit between two periods | T, P, PR | R0 | P1 |
| PF-010 | Unit-cost trend | moving-average cost of a product over time | T, PR, P | R0 | P2 |
| PF-011 | Cost inflation index | cost trend of the basket vs revenue trend | T, CAT | R0 | P3 |
| PF-012 | Contribution margin | revenue - variable costs (COGS + expenses marked variable) | T, P, PR | R2 | P1 |
| PF-013 | Contribution margin % | PF-012 / revenue | T, P | R2 | P1 |
| PF-014 | Branch contribution | revenue - COGS - expenses stamped to the branch | T, P | R2 | P1 |
| PF-015 | Operating profit (EBIT) | gross profit - operating expenses - depreciation | T, P | R2 | P1 |
| PF-016 | EBITDA | operating profit + depreciation | T, P | R2 | P2 |
| PF-017 | Net profit | operating profit - finance costs - tax (income statement bottom line) | T, P | R2 | P1 |
| PF-018 | Net margin % | PF-017 / revenue | T, P | R2 | P1 |
| PF-019 | Break-even revenue | fixed costs / contribution margin % | T, P | R2 | P1 |
| PF-020 | Break-even units | fixed costs / contribution per unit | T, PR | R2 | P3 |
| PF-021 | Margin of safety % | (revenue - break-even) / revenue | T, P | R2 | P2 |
| PF-022 | Operating leverage | change in operating profit % / change in revenue % | T | R2 | P3 |
| PF-023 | Customer profitability | gross profit (and, with R2, less cost-to-serve) per customer | CU, CS | R0 | P1 |
| PF-024 | Profit per recording user | PF-002 grouped by user | T, US | R0 | P3 |
| PF-025 | Profit by weekday / hour | PF-002 by weekday × hour | T, P | R0 | P3 |
| PF-026 | Loss-adjusted margin | gross profit - stock losses (wastage, expiry, theft, transit) | T, P, PR | R0 | P1 |
| PF-027 | Inventory gain / loss result | balance of the inventory gain and loss accounts | T, P | R0 | P2 |
| PF-028 | GMROI | gross profit / average inventory value | T, P, PR, CAT | R0 | P2 |
| PF-029 | Profit forecast (month end) | projected GP / net profit | T, P | R0 (GP) / R2 | P2 |
| PF-030 | Profit target attainment | actual / target | T, P | R0 + targets | P2 |
| PF-031 | Realised vs potential margin | margin at list price vs margin achieved | T, PR | R1 | P3 |

## PR - Products and categories

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| PR-001 | Top / bottom N products | by revenue, quantity or profit | T, P, CAT | R0 | P1 |
| PR-002 | ABC (Pareto) classes | cumulative share ranking; A = first 80 %, B = next 15 %, C = rest | T, P, CAT | R0 | P1 |
| PR-003 | Sales velocity | units sold per day | T, P, PR | R0 | P1 |
| PR-004 | Share of revenue / profit | product's share of the total | T, P, CAT | R0 | P1 |
| PR-005 | Category performance | revenue, margin, growth, share | T, P | R0 | P1 |
| PR-006 | Brand performance | the same by brand | T, P | R0 | P2 |
| PR-007 | New-product performance | revenue of products first sold in the last N days | T, P | R0 | P2 |
| PR-008 | Products not sold in N days | list with last sale date and stock on hand | P | R0 | P1 |
| PR-009 | Slow movers | velocity below a threshold with stock on hand | P | R0 | P2 |
| PR-010 | ASP trend per product | SL-014 over time | T, PR | R0 | P2 |
| PR-011 | Basket affinity | products bought together: support, confidence, lift | T, P | R0 | P2 |
| PR-012 | Cross-sell opportunities | customers who buy A and not B | CU, PR | R0 | P3 |
| PR-013 | Product x customer matrix | who buys what | CU, PR | R0 | P2 |
| PR-014 | Pack-size mix | revenue by pack size / net weight | T, CAT | R0 | P3 |
| PR-015 | Perishable vs non-perishable mix | revenue by shelf-life class (batch-tracked or not) | T, P | R0 | P2 |
| PR-016 | Margin x velocity quadrant | stars, workhorses, puzzles, dogs | PR | R0 | P2 |
| PR-017 | Catalogue health | active products without category / price / reorder point / unit conversion | CAT | R0 | P2 |
| PR-018 | Customer-specific price coverage | share of sales at a customer price vs the list | CU, PR | R0 | P3 |
| PR-019 | Substitution / cannibalisation | volume shifts between related products | PR | R3 | P3 |

## CU - Customers and CRM

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| CU-001 | Active customers | customers with an invoice in the period | T, P, CS | R0 | P1 |
| CU-002 | New customers | first invoice ever in the period; new vs returning revenue | T, P, CS | R0 | P1 |
| CU-003 | Repeat-purchase rate | customers with 2+ invoices / active customers | T, P, CS | R0 | P1 |
| CU-004 | Retention and churn | share of last period's customers who bought again; churn = no purchase in N × their usual interval | T, P, CS | R0 | P1 |
| CU-005 | Lifetime revenue and profit per customer | cumulative to date | CU, CS | R0 | P1 |
| CU-006 | Predicted lifetime value | monthly margin × expected remaining months (simple, stated assumptions) | CU, CS | R0 | P3 |
| CU-007 | RFM score and segments | recency, frequency, monetary quintiles -> Champions, Loyal, At risk, Hibernating, New | CU | R0 | P1 |
| CU-008 | Purchase cycle | median days between purchases; next expected order date; "overdue to reorder" list | CU, CS | R0 | P1 |
| CU-009 | Average order value per customer | revenue / invoices | CU, CS | R0 | P2 |
| CU-010 | Concentration | top-10 customers' share, Herfindahl index, largest-customer dependency | T, P | R0 | P1 |
| CU-011 | Customer ranking and Pareto | by revenue or profit | T, P, CS | R0 | P1 |
| CU-012 | Customer movers | largest increases / decreases vs the comparison period | CU | R0 | P1 |
| CU-013 | Cohort retention matrix | first-order month × months since | CS | R0 | P2 |
| CU-014 | Geography | customers and revenue by district / city; map heat (customer addresses carry coordinates) | CS, P | R0 | P2 |
| CU-015 | Mix by category / price category / source / stage | counts and revenue | CS | R0 | P2 |
| CU-016 | CRM funnel | lead -> prospect -> customer counts and conversion % | T, CS | R0 | P2 |
| CU-017 | Funnel velocity | days in each stage | T, CS | R1 (stage history) | P3 |
| CU-018 | Lead-source effectiveness | conversion % and revenue per source | T, CS | R0 | P2 |
| CU-019 | Interaction activity | calls / visits / notes per customer and per user; customers untouched for N days | T, CU, US | R0 | P2 |
| CU-020 | Account-manager portfolio | customers, revenue, profit, receivables per assigned manager | CS | R0 | P1 |
| CU-021 | Credit utilisation | outstanding receivable / credit limit; customers over limit | CU, CS | R0 | P1 |
| CU-022 | Payment behaviour | average days to pay, on-time payment %, overdue amount | CU, CS | R1 (due dates) | P1 |
| CU-023 | Unallocated receipts | customer money received and not applied to an invoice | CU | R0 | P2 |
| CU-024 | Cost-to-serve | delivery count, credit days × cost of capital, support effort | CU, CS | R2 | P3 |
| CU-025 | Standing-order adherence | expected deliveries from templates vs actual: missed, late, extra | CU, T | R0 | P2 |
| CU-026 | Dormancy and win-back list | customers silent beyond their cycle, with value at stake | CU | R0 | P1 |
| CU-027 | New-customer ramp | revenue in the first 30 / 60 / 90 days | T, CS | R0 | P2 |
| CU-028 | Customer profitability tiers | deciles by profit; loss-making customers | CU | R0 | P1 |
| CU-029 | Share of wallet | our sales / customer's total purchases | CU | R3 | P3 |
| CU-030 | Complaints and satisfaction | tickets, NPS | CU | R3 | P3 |

## BR - Places and structure (branch, region, organization)

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| BR-001 | League table | locations or org units ranked by revenue, profit, margin, growth, any metric | T, P | R0 | P1 |
| BR-002 | Contribution share | a place's share of the organization's total | T, P | R0 | P1 |
| BR-003 | Side-by-side comparison | any KPI for chosen places, optionally indexed to the organization average | T, P | R0 | P1 |
| BR-004 | Region roll-up and drill | org units at a chosen depth (the owner names the level "Region"), drill to branch, then location | T, P | R0 | P1 |
| BR-005 | Branch profitability after direct costs | PF-014 | T, P | R2 | P1 |
| BR-006 | Branch cash position and cash variance | cash lines stamped to the location; till over / short | P | R0 (position) / R2 (variance) | P2 |
| BR-007 | Revenue per trading day | revenue / days with sales | T, P | R0 | P2 |
| BR-008 | Stock value and turnover per place | IN-001, IN-005 by place | P | R0 | P2 |
| BR-009 | Wastage league | loss % of sales per place | T, P | R0 | P1 |
| BR-010 | Receivables by place | exposure of customers served by each place | P | R0 | P2 |
| BR-011 | Service level by place | SL-040, SL-042 | T, P | R0 | P2 |
| BR-012 | Like-for-like by place | SL-023 | T, P | R0 | P2 |
| BR-013 | New-branch ramp | revenue by days since the first sale vs the average ramp | P | R0 | P3 |
| BR-014 | Benchmark vs median / best | place metric against the median and the best place | T, P | R0 | P2 |
| BR-015 | Inter-branch transfers | volume, value, in transit, transit loss, by lane | T, P | R0 | P2 |
| BR-016 | Place target attainment | BU-001 by place | T, P | R0 | P2 |
| BR-017 | Structure hygiene | locations without an org unit; documents stamped to archived places | P | R0 | P3 |
| BR-018 | Revenue per area / per staff | needs location attributes | P | R1 | P3 |
| BR-019 | Group (multi-company) view | all organizations the viewer may read, side by side | T | R0 (list ids) / better with plan 39 | P2 |

## IN - Inventory, expiry and loss

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| IN-001 | Stock value | Σ quantity × moving-average cost, now | P, PR, CAT, BA | R0 | P1 |
| IN-002 | Stock value history | end-of-day value over time (needs a daily snapshot) | T, P, CAT | R0 | P1 |
| IN-003 | On hand / reserved / available | quantities and reservation cover | P, PR, BA | R0 | P1 |
| IN-004 | Days of cover | on hand / average daily issues over the last N days | P, PR | R0 | P1 |
| IN-005 | Inventory turnover | COGS (annualised) / average inventory | T, P, CAT | R0 | P1 |
| IN-006 | Days inventory outstanding (DIO) | 365 / turnover | T, P, CAT | R0 | P1 |
| IN-007 | Sell-through % | units sold / (opening + received) | T, P, PR | R0 | P2 |
| IN-008 | GMROI | PF-028 | T, P, CAT | R0 | P2 |
| IN-009 | Stock-outs | products with nothing on hand and recent demand; days out | T, P, PR | R0 | P1 |
| IN-010 | Estimated lost sales | average daily demand × stock-out days × price | T, P, PR | R0 | P2 |
| IN-011 | Below reorder point | `reorder_point` vs available; suggested order quantity | P, PR | R0 | P1 |
| IN-012 | Overstock | value above N days of cover | P, PR, CAT | R0 | P1 |
| IN-013 | Dead stock | no movement in N days: value, quantity | P, PR | R0 | P1 |
| IN-014 | Stock age | value by days since receipt | P, CAT | R0 | P2 |
| IN-015 | Expiry exposure | value and quantity by days to expiry: expired, 3, 7, 14, 30, later | P, PR, BA | R0 | P1 |
| IN-016 | Expired stock still on hand | should have been blocked | P, BA | R0 | P1 |
| IN-017 | Near-expiry % of stock | value expiring within N days / stock value | P, CAT | R0 | P1 |
| IN-018 | Losses by reason | wastage, damage, process loss, expiry, theft, transit loss: value, quantity, % of purchases and of COGS | T, P, PR, RS | R0 | P1 |
| IN-019 | Shrinkage % | (theft + count variance + unexplained) / sales | T, P | R0 | P1 |
| IN-020 | Count accuracy | variance between counted and expected | T, P, US | R0 | P2 |
| IN-021 | Large and frequent adjustments | adjustments by user, size and reason | T, P, US, RS | R0 | P2 |
| IN-022 | Stock value vs ledger | Σ movements vs the inventory account (control #10) | T | R0 | P1 |
| IN-023 | Transfers in transit | quantity and value on the road; transit time | T, P | R0 | P2 |
| IN-024 | Short-shipment rate | dispatched vs received on transfers | T, P | R0 | P2 |
| IN-025 | Reservation coverage | reserved / on hand; reservations about to expire | P, PR | R0 | P2 |
| IN-026 | Availability across places | available to promise by product | P, PR | R0 | P2 |
| IN-027 | Negative-stock events | where the location allows it | T, P | R0 | P3 |
| IN-028 | Oldest-batch-first adherence | share of issues taken from the oldest batch | T, P, PR | R0 | P2 |
| IN-029 | Cost layers | cost per batch and its spread | PR, BA | R0 | P3 |
| IN-030 | Stock concentration | top products' share of value; ABC by value | P, PR | R0 | P2 |
| IN-031 | Net flow | receipts vs issues per day | T, P, PR | R0 | P3 |
| IN-032 | Count coverage | share of products counted in the last 30 days | P | R0 | P3 |
| IN-033 | Replenishment plan | per place and product: demand forecast, cover, lead time -> order now / later | P, PR | R0 | P2 |
| IN-034 | Temperature / cold-chain excursions | sensor data | P, BA | R3 | P3 |

## PU - Purchasing, suppliers and payables

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| PU-001 | Purchase spend | Σ goods receipts + direct purchases | T, P, SU, SK, PR, CAT | R0 | P1 |
| PU-002 | Open purchase orders | value and count; late ones past the supplier's lead time | T, SU | R0 | P1 |
| PU-003 | PO fill rate | received / ordered; over- and short-receipts | T, SU, PR | R0 | P2 |
| PU-004 | Lead time, actual vs promised | PO -> goods receipt days vs `lead_time_days` | T, SU | R0 | P2 |
| PU-005 | On-time receipt % | receipts within the promised lead time | T, SU | R0 | P2 |
| PU-006 | Purchase price trend | average unit cost over time | T, PR, SU | R0 | P1 |
| PU-007 | Purchase price variance | receipt cost vs order price; invoice vs receipt (three-way match) | T, SU, PR | R0 | P2 |
| PU-008 | Price spread between suppliers | cheapest vs actual per product | PR, SU | R0 | P2 |
| PU-009 | Supplier concentration | top share, Herfindahl; single-source products | T, SU, PR | R0 | P2 |
| PU-010 | Spend mix | by supplier kind (farmer / company), category, preferred flag | T, SK | R0 | P2 |
| PU-011 | Direct-purchase share | spend bypassing a purchase order (a control signal) | T, P, US | R0 | P2 |
| PU-012 | Goods received, not invoiced | balance and its age | T, SU | R0 | P2 |
| PU-013 | Invoice matching exceptions | count and value of mismatches | T, SU | R0 | P3 |
| PU-014 | Payables outstanding | open supplier invoices and direct purchases | SU | R0 | P1 |
| PU-015 | Payables aging | current, 1-30, 31-60, 61-90, 90+ days past due | SU | R0 | P1 |
| PU-016 | DPO | payables / purchases × days | T | R0 | P2 |
| PU-017 | Payments due | next 7 / 14 / 30 days | T, SU | R0 | P1 |
| PU-018 | Payments made | by period and method (cash, bank, mobile banking) | T, SU, PM | R0 | P1 |
| PU-019 | Late / early payment rate | payment date vs terms (`payment_terms_days`) | T, SU | R0 | P3 |
| PU-020 | Unallocated supplier payments | advances not applied to an invoice | SU | R0 | P2 |
| PU-021 | Supplier scorecard | price, lead time, fill rate and loss rate of its batches combined | SU | R0 | P2 |
| PU-022 | Purchase-to-sale spread | sale price - purchase cost per product | T, PR | R0 | P2 |
| PU-023 | Procurement cycle time | order -> receipt -> invoice -> payment | T, SU | R0 | P3 |
| PU-024 | Supplier activity | active, new, dormant suppliers | T, SK | R0 | P3 |
| PU-025 | Farmer payment cadence | days to pay individual suppliers; mobile-banking share | T, SK | R0 | P2 |
| PU-026 | Raw-material yield | input litres to output kg | T, PR | R3 (production) | P3 |
| PU-027 | Landed cost | freight, duty, handling added to cost | T, PR | R3 | P3 |
| PU-028 | Purchase returns | goods sent back | T, SU | R2 (plan 43 X5) | P3 |

## FN - Finance: expenses, profit statements, cash, ratios

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| FN-001 | Operating expenses | Σ expense postings excluding COGS | T, P, AC | R2 | P1 |
| FN-002 | Daily expenses | expenses per day; average per day; weekday pattern | T, P, AC | R2 | P1 |
| FN-003 | Monthly expenses | month series; month-on-month change | T, P, AC | R2 | P1 |
| FN-004 | Fixed vs variable cost split | by the account's cost behaviour | T, P | R2 | P1 |
| FN-005 | Committed fixed costs | monthly total of active recurring templates | T, P | R2 | P1 |
| FN-006 | Variable cost % of revenue | variable costs / revenue | T, P | R2 | P2 |
| FN-007 | Expense ratio | operating expenses / revenue | T, P | R2 | P1 |
| FN-008 | Expense tree drill-down | group -> account -> voucher | T, P, AC | R2 | P1 |
| FN-009 | Largest and unusual expenses | top lines; amounts far above the account's norm | T, AC | R2 | P2 |
| FN-010 | Payroll cost | salaries and wages, % of revenue | T, P | R2 (payroll as vouchers) / R3 (HR) | P2 |
| FN-011 | Occupancy cost per branch | rent, utilities | T, P | R2 | P2 |
| FN-012 | Expense per branch and per revenue taka | expenses / place revenue | T, P | R2 | P2 |
| FN-013 | Cost per unit sold | (COGS + operating expenses) / units | T, PR, P | R2 | P3 |
| FN-014 | Marketing spend and return | marketing expense vs new-customer revenue | T, CS | R2 | P3 |
| FN-015 | Income statement | revenue, COGS, gross profit, expenses by group, operating profit, net profit, with comparatives | T, P | R2 | P1 |
| FN-016 | Balance sheet | assets, liabilities, equity as of a date | T | R2 | P1 |
| FN-017 | Cash-flow statement | direct method: receipts and payments by kind | T | R2 | P2 |
| FN-018 | Trial balance by place and period | and drill to the journal | T, P, AC | R0 | P1 |
| FN-019 | Working capital | current assets - current liabilities | T | R2 | P2 |
| FN-020 | Current ratio and quick ratio | | T | R2 | P2 |
| FN-021 | Cash position | cash in hand + bank, now; trend | T, P, AC | R0 | P1 |
| FN-022 | Cash in and cash out | by kind: customer receipts, supplier payments, expenses, owner | T, P | R0 / R2 | P1 |
| FN-023 | Cash burn and runway | cash / average monthly net outflow | T | R2 | P3 |
| FN-024 | Cash conversion cycle | DSO + DIO - DPO | T | R0 | P2 |
| FN-025 | Receivables and DSO | AR / revenue × days; collection effectiveness | T, CU | R0 | P1 |
| FN-026 | Receivables aging | current, 1-30, 31-60, 61-90, 90+ days past due; overdue % | CU, P | R1 (due dates) | P1 |
| FN-027 | Expected collections | next 7 / 14 / 30 days from due dates and behaviour | T, CU | R1 | P2 |
| FN-028 | Owner positions | capital, drawings, shareholder loan balances and movements | T | R0 | P2 |
| FN-029 | Bad debt and write-offs | | T, CU | R2 (plan 43 X4) | P3 |
| FN-030 | Tax | VAT payable, income-tax provision | T | R3 | P3 |
| FN-031 | Fixed assets and depreciation | register, depreciation, return on assets | T | R3 | P3 |
| FN-032 | Budget vs actual | revenue, expense, profit by account × period × place | T, P, AC | R2 | P1 |
| FN-033 | Variance analysis | favourable / unfavourable and its drivers | T, P, AC | R2 | P2 |
| FN-034 | Rolling forecast vs budget | | T | R2 | P3 |
| FN-035 | Finance costs | interest, loan service | T | R3 | P3 |
| FN-036 | Return on equity / capital employed | | T | R2 | P3 |
| FN-037 | Equity roll-forward | opening + profit - drawings + capital = closing | T | R2 | P3 |
| FN-038 | Period status | open periods, days since last close, unposted items | T | R0 | P2 |
| FN-039 | Journal controls | manual journals, backdated share, reversal rate | T, US | R0 | P2 |
| FN-040 | Till over / short | counted cash vs expected, by location and day | T, P, US | R2 | P2 |
| FN-041 | Bank reconciliation status | unmatched items | T | R3 | P3 |
| FN-042 | Inter-company balances | | T | R3 | P3 |
| FN-043 | Profit bridge | revenue -> gross profit -> operating profit -> net profit waterfall | T, P | R2 | P1 |
| FN-044 | Close timeliness | days from the end of a period (quarter, year) to its close | T | R2 | P2 |
| FN-045 | Close checklist completion | checks passed or attested / checks required, per period | T | R2 | P2 |
| FN-046 | Reopen rate | periods reopened / periods closed, with the reasons given | T, US | R2 | P3 |
| FN-047 | Capital paid and capital calls outstanding | per shareholder: called, received, outstanding, overdue | T, US | R2 | P1 |
| FN-048 | Shareholder loans | balance the business owes each shareholder, movements, repayments due | T | R2 | P1 |
| FN-049 | Advances and loans to related parties | what each shareholder or staff member owes the business, age, recoveries | T | R2 | P1 |
| FN-050 | Net position per shareholder | capital + loan - advances - drawings, with the equity roll-forward per person | T | R2 | P2 |

## OP - Operations and productivity

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| OP-001 | Documents per day by type | orders, deliveries, invoices, receipts, goods receipts, adjustments | T, P | R0 | P2 |
| OP-002 | Throughput per user | documents and lines per hour | T, US | R0 | P2 |
| OP-003 | Entry lag | created - occurred (how late data is keyed) | T, P, US | R0 | P2 |
| OP-004 | Reversal rate | by document type, place, user | T, P, US | R0 | P2 |
| OP-005 | Cycle times | order -> delivery -> invoice -> receipt | T, P | R0 | P2 |
| OP-006 | Open drafts aging | draft orders not confirmed in N days | P, US | R0 | P2 |
| OP-007 | Stock-count schedule adherence | counts due vs done | P | R0 | P3 |
| OP-008 | Delivery load next days | deliveries scheduled per day vs recent average | T, P | R0 | P2 |
| OP-009 | Capacity utilisation | deliveries per vehicle / route | T, P | R3 | P3 |
| OP-010 | Tomorrow's demand | quantity per product and place due for delivery | T, P, PR | R0 | P2 |

## BU - Targets and plans

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| BU-001 | Target attainment % | actual / target for any metric | T, P | R0 + targets | P1 |
| BU-002 | Pace to target | required daily run-rate for the rest of the period vs the current run-rate | T, P | R0 + targets | P1 |
| BU-003 | Target history | attainment per period | T, P | R0 + targets | P2 |
| BU-004 | Budget variance | see FN-032 | T, P, AC | R2 | P1 |
| BU-005 | Forecast accuracy | forecast vs actual error | T | R0 | P3 |

## DQ - Data quality and ledger controls

| ID | KPI | Definition | Slice by | Ready | Pri |
|---|---|---|---|---|---|
| DQ-001 | Invoices vs revenue account | Σ invoice totals - GL sales revenue (must be 0) | T | R0 | P1 |
| DQ-002 | Delivery cost vs COGS account | Σ delivery cost - GL COGS (must be 0) | T | R0 | P1 |
| DQ-003 | Stock value vs inventory account | control #10 | T | R0 | P1 |
| DQ-004 | Receivable control vs customer balances | | T | R0 | P1 |
| DQ-005 | Payable control vs supplier balances | | T | R0 | P1 |
| DQ-006 | Stock balances vs movements | control #2 | T, P | R0 | P1 |
| DQ-007 | Trial balance is zero | control #3 | T | R0 | P1 |
| DQ-008 | Stale drafts | documents in draft for N days | P | R0 | P2 |
| DQ-009 | Facts without a place | share of ledger lines with no location (organization-level) | T | R0 | P3 |
| DQ-010 | Master-data gaps | products without category / price; customers without district / terms; locations without org unit | CAT | R0 | P2 |
| DQ-011 | Impossible values | negative stock where not allowed, zero-price lines, future-dated facts | T, P | R0 | P2 |
| DQ-012 | Freshness | age of the newest fact per source; refresh lag | - | R0 | P1 |
| DQ-013 | Open periods past due | periods not closed N days after the end | T | R0 | P2 |
| DQ-014 | Metric definition changes | version log | - | R0 | P3 |
| DQ-015 | Data-health score | share of the controls above that pass | - | R0 | P2 |
| DQ-016 | Related-party balances vs control accounts | Σ every person's balance = the capital / loan / advance / drawings account (must be 0 difference) | T | R2 | P1 |

## AN - Analyzers (multi-step analysis built on the same engine)

| ID | Analyzer | What it answers | Needs | Ready | Pri |
|---|---|---|---|---|---|
| AN-001 | Pareto / ABC | which few items carry most of the value | any additive metric by any dimension | R0 | P1 |
| AN-002 | Price-volume-mix bridge | why profit or revenue changed between two periods | revenue, quantity, cost by product | R0 | P1 |
| AN-003 | Contribution analysis | which members explain a change | any metric by dimension | R0 | P1 |
| AN-004 | RFM | customer segments from recency, frequency, monetary value | invoice history | R0 | P1 |
| AN-005 | Cohort retention | do customers acquired in month X keep buying | invoice history | R0 | P2 |
| AN-006 | Aging buckets | how overdue open items are | open receivables / payables with due dates | R1 | P1 |
| AN-007 | Funnel | where leads drop out | customer stages | R0 | P2 |
| AN-008 | Anomaly detection | which numbers are unusual for this weekday and season | a time series | R0 | P2 |
| AN-009 | Forecast | where a metric is heading, with an error band | a time series | R0 | P3 |
| AN-010 | Basket affinity | products that sell together | invoice lines | R0 | P2 |
| AN-011 | Price elasticity (descriptive) | how volume reacted to price changes | prices, quantities | R0 | P3 |
| AN-012 | What-if | effect on profit of a price / cost / volume change | revenue, quantity, cost by product | R0 | P3 |
| AN-013 | Churn risk (rule-based) | customers likely to lapse, with value at stake | purchase cycle | R0 | P2 |
| AN-014 | Cash forecast (13 weeks) | expected receipts, payments, recurring costs -> cash | due dates, recurring templates | R2 | P3 |
| AN-015 | Stock-out risk | products that will run out before the next supply | cover, lead time, demand | R0 | P2 |
| AN-016 | Replenishment suggestions | what to order, where, when | demand, cover, lead time | R0 | P2 |
| AN-017 | Narrative insights | plain-language highlights of the above | all | R0 | P2 |

---

## RP - The standard report library (what the "Reports" page lists)

A **report** is a named, parameterised question with a declared **date mode**, so the screen always shows the right picker. Reports are definitions in code (like metrics) plus any report the owner saves; the books' statements are listed here too and open the accounting endpoints. Nothing below needs a new engine - each is a query or an analyzer with a layout.

**Date modes.** `DAY` one date (daily sales, day-end cash book). `RANGE` a from-date and a to-date, picked on a calendar or from presets ("last 7 days", "this month", "last quarter"). `AS_OF` one date: the position at the end of that day (balance sheet, stock valuation, aging). `FISCAL` pick a fiscal year, quarter or month from the real fiscal calendar ("Q2 FY2026-27", "Oct 2026"). Every mode can add a comparison (previous period, same period last year, custom range) where it makes sense. Dates are in the organization's time zone; the earliest selectable date is the start of the first fiscal year, the latest is today (forward ranges only for "due" reports).

| Key | Report | Date mode | Parameters (besides the date) | Source | Ready | Pri |
|---|---|---|---|---|---|---|
| RP-S01 | Daily sales report | DAY | place, user | sales | R0 | P1 |
| RP-S02 | Sales summary with comparison | RANGE | place, segment | sales | R0 | P1 |
| RP-S03 | Sales by product and category | RANGE | place, category, customer segment | sales | R0 | P1 |
| RP-S04 | Sales by customer | RANGE | place, segment | sales | R0 | P1 |
| RP-S05 | Sales by branch and region | RANGE | org-unit depth | sales | R0 | P1 |
| RP-S06 | Sales by hour and weekday | RANGE | place | sales | R0 | P2 |
| RP-S07 | Profit report (gross profit by product, customer, branch) | RANGE | place, product, customer | sales | R0 | P1 |
| RP-S08 | Orders, backlog and deliveries due | DAY or RANGE | place, customer | sales | R0 | P1 |
| RP-S09 | Unbilled deliveries | AS_OF | place, customer | sales | R0 | P1 |
| RP-S10 | Sold price against list price | RANGE | product, customer | sales | R1 | P3 |
| RP-C01 | Customer statement | RANGE | customer | accounting | R0 | P1 |
| RP-C02 | Receivables aging | AS_OF | place, customer | accounting | R1 | P1 |
| RP-C03 | Customer ranking and Pareto | RANGE | place, segment | sales | R0 | P1 |
| RP-C04 | Customer segments (RFM) | AS_OF | place | sales | R0 | P2 |
| RP-C05 | Lapsed customers and win-back | AS_OF | days without a purchase, account manager | sales | R0 | P1 |
| RP-C06 | Credit exposure against limit | AS_OF | customer, account manager | accounting | R0 | P1 |
| RP-I01 | Stock valuation | AS_OF | place, category | inventory | R0 | P1 |
| RP-I02 | Stock card (movements of a product) | RANGE | product, place, reason | inventory | R0 | P1 |
| RP-I03 | Expiry report | AS_OF | place, days-to-expiry buckets | inventory | R0 | P1 |
| RP-I04 | Losses and wastage | RANGE | reason, place, product | inventory | R0 | P1 |
| RP-I05 | Reorder and replenishment list | AS_OF | place | inventory | R0 | P1 |
| RP-I06 | Dead and slow stock | AS_OF | days without movement, place | inventory | R0 | P1 |
| RP-I07 | Transfers in transit | AS_OF | from / to place | inventory | R0 | P2 |
| RP-I08 | Stock-count variance | RANGE | place, user | inventory | R0 | P2 |
| RP-P01 | Purchases by supplier | RANGE | place, supplier kind | purchasing | R0 | P1 |
| RP-P02 | Supplier statement | RANGE | supplier | accounting | R0 | P1 |
| RP-P03 | Payables aging | AS_OF | supplier | accounting | R0 | P1 |
| RP-P04 | Payments due calendar | RANGE (forward) | supplier | purchasing | R0 | P1 |
| RP-P05 | Price variance and supplier scorecard | RANGE | supplier, product | purchasing | R0 | P2 |
| RP-P06 | Open purchase orders | AS_OF | supplier | purchasing | R0 | P1 |
| RP-F01 | Income statement | RANGE or FISCAL | place, comparison, statement layout | accounting | R2 | P1 |
| RP-F02 | Balance sheet | AS_OF or FISCAL | comparison, layout | accounting | R2 | P1 |
| RP-F03 | Cash-flow statement | RANGE or FISCAL | comparison, layout | accounting | R2 | P1 |
| RP-F04 | Trial balance | AS_OF or RANGE | place, account level | accounting | R0 | P1 |
| RP-F05 | General ledger (account activity) | RANGE | account, place, partner | accounting | R0 | P1 |
| RP-F06 | Daily cash book | DAY | cash account, place | accounting | R2 | P1 |
| RP-F07 | Expense summary and register | RANGE | account group, place, payee | accounting | R2 | P1 |
| RP-F08 | Fixed and variable cost | RANGE | place | accounting | R2 | P1 |
| RP-F09 | Budget against actual | FISCAL or RANGE | budget version, place | accounting | R2 | P1 |
| RP-F10 | Journal register | RANGE | source document type, user | accounting | R0 | P2 |
| RP-F12 | Shareholder statement (one person: capital, loans, advances, drawings, net) | RANGE or AS_OF | related party | accounting | R2 | P1 |
| RP-F13 | Shareholder summary and capital calls | AS_OF | related party kind | accounting | R2 | P1 |
| RP-F11 | Till sessions and cash over / short | RANGE | place, user | accounting | R2 | P2 |
| RP-X01 | Month-end pack | FISCAL month | pack contents | accounting | R2 | P1 |
| RP-X02 | Quarter-end pack | FISCAL quarter | pack contents | accounting | R2 | P1 |
| RP-X03 | Year-end pack | FISCAL year | pack contents | accounting | R2 | P1 |
| RP-X04 | Close status and checklist | AS_OF | fiscal year | accounting | R2 | P1 |
| RP-M01 | Owner's daily brief | DAY | place | analytics | R0 | P1 |
| RP-M02 | Weekly review | RANGE (week) | place | analytics | R0 | P1 |
| RP-M03 | Branch comparison | RANGE | chosen KPIs, places | analytics | R0 | P1 |
| RP-M04 | Target attainment | FISCAL or RANGE | metric, place | analytics | R0 | P2 |
| RP-M05 | Data quality and controls | AS_OF | - | analytics | R0 | P1 |

## Totals (computed from the tables above)

| Domain | KPIs |
|---|---:|
| OV - Owner overview tiles | 17 |
| SL - Sales | 50 |
| PF - Profit and margin | 31 |
| PR - Products | 19 |
| CU - Customers and CRM | 30 |
| BR - Places and structure | 19 |
| IN - Inventory, expiry, loss | 34 |
| PU - Purchasing, suppliers, payables | 28 |
| FN - Finance | 50 |
| OP - Operations | 10 |
| BU - Targets and plans | 5 |
| DQ - Data quality and controls | 16 |
| AN - Analyzers | 17 |
| **Total** | **326** |

| Readiness (first requirement named) | KPIs | Meaning |
|---|---:|---|
| R0 | 243 | computable from data that exists today |
| R1 | 12 | needs a small additive change in an existing module |
| R2 | 58 | needs the financial foundations (plans 41 and 43) |
| R3 | 13 | needs a feature still deferred (VAT, production, HR, fixed assets, multi-currency, bank feeds) |

| Priority | KPIs | Of which R0 |
|---|---:|---:|
| P1 | 130 | 102 |
| P2 | 134 | 111 |
| P3 | 62 | 30 |

A row such as "R0 (overdue: R1)" counts under R0: it is partly available now and fully available once its named change lands. **Readiness is about the data, not the engine:** once the engine exists, every R0 row is a metric definition plus, at most, one query in the owning module.

The **report library** (RP) lists **52 standard reports**, counted separately: each is a parameterised view of the KPIs above or of the books.
