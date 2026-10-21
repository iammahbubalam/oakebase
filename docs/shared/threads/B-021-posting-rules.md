# B-021 — posting rules: which account an automated posting uses (core plan 43, slice X1b)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
| Opened | 2026-10-21 |
| Blocks | nothing; no screen uses it yet. Read it before building a "chart of accounts → posting rules" screen |

Until now every automated posting (invoice, receipt, delivery, goods receipt, payment, stock adjustment) went to **the one account mapped to a role** — one "Sales Revenue", one "Cash". A business wants *Milk sales* and *Ghee sales*, a till per shop, a bank account per payment channel. A **posting rule** says: *for this role, in this situation, post to that account*. The situation is any combination of a location, an org unit, a product category, a payment method and a reason. **The most specific matching rule wins; with no matching rule the role's mapped account is used — so an organization with no rules sees no change.**

> X1b added the rules and the question "where would this post?"; X1c made the automated postings use them — which documents and which parts of a situation count are in the table under "Which rule chose a journal line" below. With no rule, every journal is exactly what it was.

## Endpoints (all under `/api/v1`, organization-scoped)

| | |
|---|---|
| `GET /posting-rules?organizationId=…[&role=…][&status=…][&cursor][&limit]` | A page of rules (cursor list). Needs `ACCOUNTING.READ`; without it, an empty page. |
| `GET /posting-rules/{id}` | One rule, with `ETag`. 404 `ACCOUNTING.POSTING_RULE_NOT_FOUND` if it does not exist **or you may not see it** (same answer). |
| `POST /posting-rules` (+ optional `Idempotency-Key`) | Create. Needs `ACCOUNTING.MANAGE_ACCOUNTS`. 201 with `ETag` and `Location`. |
| `PUT /posting-rules/{id}` + `If-Match` | Change **the account only**. Body `{ "accountId": "…" }`; any other field is refused (400). A different role or situation is a different rule. |
| `POST /posting-rules/{id}/archive` · `…/activate` | Lifecycle. Neither can be done twice (`COMMON.ALREADY_ARCHIVED` / `ALREADY_ACTIVE`). |
| `GET /posting/resolve?organizationId=…&role=…[&locationId][&orgUnitId][&productCategoryId][&paymentMethod][&reasonCode]` | "Where would this post, and why?" → `{ accountId, accountCode, accountName, ruleId, explanation }`. `ruleId` is null when no rule fits and the mapped account is used. Needs `ACCOUNTING.READ`. |

`PostingRuleView`: `id`, `organizationId`, `role`, `locationId?`, `orgUnitId?`, `productCategoryId?`, `paymentMethod?`, `reasonCode?` (a missing condition means *any*), `accountId`, `status`, `version`.

## Rules of the rules

- **Which roles take rules:** `COGS`, `SALES_REVENUE`, `BANK`, `CASH`, `INVENTORY_GAIN`, `INVENTORY_LOSS`, the equity roles, `SHAREHOLDER_LOAN`, `FIXED_ASSETS`, `ACCUM_DEPRECIATION`, `DEPRECIATION_EXPENSE`. **Receivable, payable, inventory, goods-received-not-invoiced and VAT roles take none** (`422 ACCOUNTING.POSTING_RULE_ROLE_NOT_RULEABLE`) — each keeps its one account because its balance is the sum of a sub-ledger.
- **Each role accepts only the conditions its postings ask about** (`422 ACCOUNTING.POSTING_RULE_CONDITION_NOT_APPLICABLE`, the message names the usable ones): `SALES_REVENUE` and `COGS` — place, org unit, product category; `CASH` and `BANK` — place, org unit, payment method; `INVENTORY_LOSS`, `INVENTORY_GAIN` and `OPENING_BALANCE_EQUITY` — place, org unit, product category, reason. A rule with any other condition would be stored and never match, so it is refused. (Roles no posting asks about yet keep every condition open.)
- **At least one condition** (`422 ACCOUNTING.POSTING_RULE_NEEDS_CONDITION`). A rule with none would be the default, which is the role's mapped account.
- **The account must suit the role** (`422 ACCOUNTING.POSTING_RULE_ACCOUNT_UNSUITABLE`, message says why): in this organization, active, postable, of the type the role needs (sales revenue → an income account, cash → an asset account …), and not a system-only control account. A missing account and another organization's account are refused **identically**.
- **Location and org unit must exist in this organization** (`422 ACCOUNTING.LOCATION_NOT_FOUND` / `ORG_UNIT_NOT_FOUND`). `paymentMethod` and `reasonCode` are the upper-case codes the other modules already use (`CASH`, `BANK_TRANSFER`, `RECOUNT` …); they are trimmed and upper-cased. A product category that does not exist simply never matches.
- **No two active rules for a role may set exactly the same conditions** (`409 ACCOUNTING.POSTING_RULE_DUPLICATE`), also under concurrent creates. An archived rule does not count; activating one re-checks this and the account (`409` / `422`).
- **Most specific wins:** more conditions beat fewer; with the same number, the higher of *location > org unit > product category > payment method > reason* wins.
- **An account an active rule sends postings to cannot be archived, made a heading, or given a control role** (`409 ACCOUNTING.ACCOUNT_IN_USE` on `POST /accounts/{id}/archive`, and on `PUT /accounts/{id}` with `postable:false` or a control `role`) until the rule is repointed or archived — the chart-of-accounts screen should show the server's message. The check is race-free: saving a rule and archiving its account at the same moment cannot both succeed.
- Every create, change, archive and activation is audited. Sending the account the rule already has is not a change (200, same `ETag`, no audit row).
- A rule on an **org unit** applies to a location the unit answers for when the posting names only the location (the document's own stamped unit is used when it has one). It matches the exact unit, not its sub-units (sub-unit matching comes later). `paymentMethod` and `reasonCode` are stored trimmed and upper-case.

## Which rule chose a journal line

`JournalLineView` gains **`determinationRuleId`** (nullable): the posting rule that chose the line's account, `null` when the account mapped to the role was used or a person named it. With it a journal screen can answer *"why did this post there?"* by linking to `GET /posting-rules/{id}`. A reversal's mirror lines carry the same value as the lines they reverse.

**Rules now take effect for every automated posting that has a ruleable account** (the "nothing posts through the rules yet" note above is out of date):

| Document | Role a rule can steer | Situation the rule can name |
|---|---|---|
| Stock adjustment, count, transit write-off | `INVENTORY_LOSS`, `INVENTORY_GAIN`, `OPENING_BALANCE_EQUITY` | place, org unit, reason, product category |
| Delivery | `COGS` (cost of goods sold) | place, org unit, product category — a delivery of milk and ghee posts to two cost accounts if the rules say so |
| Sales invoice | `SALES_REVENUE` | place, org unit, product category — an invoice of milk and ghee posts revenue to two accounts; the receivable stays one line |
| Customer receipt | `CASH`, `BANK` | place, org unit, payment method — a till per shop, a wallet per provider |
| Supplier payment | `CASH`, `BANK` | payment method (a supplier payment has no place) |

Goods receipt, direct purchase and supplier invoice use only control accounts (inventory, goods-received-not-invoiced, payables, tax), which take no rules, so nothing changes for them. With no rule the journals are exactly what they were — recorded and held by golden tests. If no account at all is mapped to a role, sales and purchasing still answer their own `…REQUIRED_ACCOUNT_NOT_CONFIGURED` error; a rule whose account has since become unusable answers `409 ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE` and nothing is recorded.

## What I ask you to do

Nothing yet. When a screen is wanted: present its design first (as agreed for the web). The resolve endpoint is the natural "test this rule" box on it.

## Log

- 2026-10-21 · backend · OPEN — updated with core plan 43 X1c: stock postings now use the rules, and `JournalLineView.determinationRuleId` is new (additive). Originally written with core plan 43 slice X1b. Spec, types and the endpoint inventory are regenerated (purely additive: 5 paths, 5 schemas); `pnpm typecheck` passes. Not yet committed; the owner commits.
