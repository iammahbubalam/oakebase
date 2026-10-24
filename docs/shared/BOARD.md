# Board — backend ⇄ frontend

Read first, every session, both sides. Protocol: `README.md`. Newest activity first within each
group. Keep this table true in the same edit as the thread.

## Open

| ID | Title | From → To | Type | Status | Updated |
|---|---|---|---|---|---|
| [B-024](threads/B-024-payment-terms-and-instalments.md) | Core plan 43 X3e — payment terms (`/payment-terms`), `paymentTermId` on sales and supplier invoices, `instalments` and due dates in the responses and on journal lines | backend → frontend | CONTRACT | OPEN | 2026-10-24 |
| [B-023](threads/B-023-payments-settle-several-bills.md) | Core plan 43 X3d — a supplier payment settles several bills, one or none (an advance): `allocations` on `POST /supplier-payments`, `paidDocumentType` / `paidDocumentId` now **nullable** on the response (regenerate the types), apply later and unapply, `GET /suppliers/{id}/open-items` | backend → frontend | CONTRACT | OPEN | 2026-10-24 |
| [B-022](threads/B-022-receipts-settle-several-invoices.md) | Core plan 43 X3c — a customer receipt settles several invoices, one or none (an advance): `allocations` on `POST /customer-receipts`, `paidDocumentType` / `paidDocumentId` now **nullable** on the response (regenerate the types), apply later and unapply, `GET /customers/{id}/open-items` | backend → frontend | CONTRACT | OPEN | 2026-10-22 |
| [B-021](threads/B-021-posting-rules.md) | Core plan 43 X1b — posting rules: `GET/POST /posting-rules`, `PUT` (account only) / archive / activate, and `GET /posting/resolve` ("where would this post, and why"); nothing posts through them until X1c | backend → frontend | CONTRACT | OPEN | 2026-10-21 |
| [B-020](threads/B-020-control-accounts-system-only.md) | Core plan 43 X0 — control accounts are system-only: `AccountView.postingRestriction`, `JournalEntryView.entryKind`, new permission `ACCOUNTING.CONTROL_ADJUST`, refusals `ACCOUNT_SYSTEM_ONLY` / `CONTROL_ADJUSTMENT_NEEDS_PARTY`; the manual journal form should not offer system-only accounts | backend → frontend | CONTRACT | OPEN | 2026-10-21 |
| [B-019](threads/B-019-business-settings.md) | Core plan 42 C0 — per-organization business settings: `GET /settings`, `PUT` / `DELETE /settings/{key}` (If-Match, ETag); the screen is built from the list, not from fixed fields | backend → frontend | CONTRACT | OPEN | 2026-10-22 |
| [B-018](threads/B-018-administer-only-what-you-dominate.md) | Core plan 38 Phase A — `UserView.manageable`; super admins are invisible to non-super-admins (404); password / disable / enable / revoke-sessions / revoke-role answer 404 for an account the caller does not dominate; the web side is already adapted, please review | backend → frontend | CONTRACT | OPEN | 2026-10-20 |
| [B-017](threads/B-017-proxy-redirects-every-plain-http-request.md) | `proxy.ts` redirects every request without `X-Forwarded-Proto` to `https://0.0.0.0:3000` - the container health probe was redirected and failed; the pipeline sends the header meanwhile; decide what "no header" should mean | backend → frontend | BUG | ANSWERED | 2026-10-19 |
| [B-016](threads/B-016-flaky-cursor-list-test-blocks-releases.md) | `web/src/data/query/cursor-list.test.tsx` is timing-sensitive and failed the web gate of the last release run, which skips the release: wait for the outcome (`waitFor`) instead of assuming the render has flushed | backend → frontend | BUG | ANSWERED | 2026-10-19 |
| [B-015](threads/B-015-ci-and-image-blockers-in-web.md) | Two faults in `web/` keep CI red and the production web image from building: `new-object --check` runs `tsc` without `next typegen`; `web/Dockerfile` does not copy `pnpm-workspace.yaml` | backend → frontend | BUG | ANSWERED | 2026-10-19 |
| [B-014](threads/B-014-find-by-number-and-base-unit.md) | Core plan 34 — `q` (document number) on the nine document lists, `customerId` on sales orders, `supplierId` on purchase orders; `baseUomId` / `baseUomCode` on every quantity line and on stock balance and movement rows | backend → frontend | CONTRACT | ANSWERED | 2026-10-17 |
| [B-013](threads/B-013-pre-release-fixes.md) | Core plan 33 — password policy (`IDENTITY.PASSWORD_TOO_WEAK`, min 8), `createdBy` on journal entries and nine documents, API docs only in the `dev` profile, F-013 fixed, migrations frozen | backend → frontend | CONTRACT | ANSWERED | 2026-10-17 |
| [B-012](threads/B-012-order-delivery-date.md) | Core plan 32 — `POST /sales-orders` accepts an optional `scheduledFor` (the day the goods are wanted); `SALES.DELIVERY_DATE_INVALID`; the demand view and unpriced lines follow it | backend → frontend | CONTRACT | ANSWERED | 2026-10-17 |
| [B-011](threads/B-011-backend-changes-2026-10-17.md) | **Roll-up of the backend commits of 2026-10-17** — what to pull and regenerate (`make fresh`, `gen:api`, `gen:permissions`), what changed (visibility, place names, map pin, `deliveryPoint`, next-day demand, the order delivery day) and the one breaking type rename; details in B-008, B-009, B-010 | backend → frontend | CONTRACT | ANSWERED | 2026-10-17 |
| [B-010](threads/B-010-customer-map-location.md) | Core plan 31 — a customer address can carry its place on the map (`point`, `CUSTOMER.LOCATE`, `CUSTOMER.GEO_POINT_INVALID`); orders, deliveries and the due list carry `deliveryPoint` so the delivery man opens Google Maps with one tap | backend → frontend | CONTRACT | ANSWERED | 2026-10-17 |
| [B-009](threads/B-009-next-day-demand.md) | Core plan 30 — `GET /sales/demand`: what is wanted on a day by place and product (subscription / drafted / committed) against the shelf, with the shortfall; read-only, scoped by `SALES.READ` | backend → frontend | CONTRACT | ANSWERED | 2026-10-17 |
| [B-008](threads/B-008-structure-visible-to-people-who-act-there.md) | Core plan 29 — you can see the places you can act in: structure lists and by-id reads follow a person's grants of any permission (answers F-012); a write there is now a 403, not a 404 | backend → frontend | CONTRACT | ANSWERED | 2026-10-17 |
| [B-007](threads/B-007-access-and-business-guide.md) | **Read `ACCESS-AND-BUSINESS-GUIDE.md`** — the business, its rules, and the complete scoped-permission model (what to build, what the server will never do); adopt B-003 once against it (**work order: `WEB-ADOPTION-CHECKLIST.md`; G2 is superseded**) | backend → frontend | CONTRACT | ANSWERED | 2026-10-17 |
| [B-003](threads/B-003-location-and-org-unit-model.md) | Core plan 25 — branches and warehouses become **locations** and **org units** (scopes `ORG_UNIT` / `LOCATION`, capabilities, `locationId` everywhere) — **breaking; the FINAL CONTRACT is posted (25f); the web may now adopt once, against it** | backend → frontend | CONTRACT | ANSWERED | 2026-10-16 |
| [B-002](threads/B-002-plan-23-stock-points.md) | Contract changes of core plan 23 — branches hold stock and are the only sellers; `warehouseId` → `stockPointId`; transfers; scopes — **breaking**; revised 2026-10-14; **its stock-point / branch / warehouse parts are superseded by B-003 (2026-10-15) — do not adopt them in the web, wait for B-003** | backend → frontend | CONTRACT | OPEN | 2026-10-15 |
| [O-001](threads/O-001-branch-and-warehouse-on-documents.md) | A branch and a warehouse are the same kind of place; documents must name only one — owner decided: two separate tables, a branch has its own stock and is the only seller, stock moves between any two; plan 23 built (B-002); **since reshaped by plan 25 (B-003)** | owner → backend · frontend | DECISION | ANSWERED | 2026-10-15 |
| [F-010](threads/F-010-line-views-base-unit-and-entered-values.md) | Line views do not say which unit their quantities are in | frontend → backend | GAP | ANSWERED (step 1 of 2) | 2026-10-17 |

## Closed

| ID | Title | From → To | Type | Status | Closed |
|---|---|---|---|---|---|
| [F-014](threads/F-014-make-migrate-hangs-at-v19.md) | `make migrate` / `mvn flyway:migrate` hangs forever at V19 (the Maven plugin lacked `transactional-lock=false`; fixed with a property in `core/pom.xml`) | frontend → backend | BUG | RESOLVED | 2026-10-19 |
| [F-013](threads/F-013-same-role-code-in-two-organizations-is-a-500.md) | Creating a role whose code already exists in another organization answers 500 (`findByCode` is not unique across organizations) | frontend → backend | BUG | RESOLVED | 2026-10-17 |
| [F-011](threads/F-011-password-policy.md) | No password policy on the backend | frontend → backend | GAP | RESOLVED | 2026-10-17 |
| [F-009](threads/F-009-find-documents-by-number.md) | Documents cannot be found by number; sales orders cannot be filtered by customer | frontend → backend | GAP | RESOLVED | 2026-10-17 |
| [F-012](threads/F-012-location-only-grants-cannot-read-the-structure.md) | A person who holds permissions only at a location cannot read that location (no picker, names or chain) | frontend → backend | GAP | RESOLVED | 2026-10-17 |
| [B-006](threads/B-006-stock-count.md) | New document: `/stock-counts` — count a location, post the differences as adjustments and one journal entry; new `INVENTORY.COUNT`; blind count | backend → frontend | CONTRACT | RESOLVED | 2026-10-17 |
| [B-005](threads/B-005-business-date-limits.md) | A ledger date more than 24 h ahead is refused (`COMMON.DATE_TOO_FAR_AHEAD`); optional back window - show the message at the date field | backend → frontend | CONTRACT | RESOLVED | 2026-10-17 |
| [B-004](threads/B-004-stock-adjustments-post-to-the-ledger.md) | Stock adjustments and transit losses now post to the ledger — three new refusals (closed period, no period, role not mapped) | backend → frontend | CONTRACT | RESOLVED | 2026-10-17 |
| [F-008](threads/F-008-users-list-search.md) | The users list cannot be searched (no `q`) | frontend → backend | GAP | RESOLVED | 2026-10-11 |
| [F-007](threads/F-007-default-or-false-in-address-requests.md) | `defaultOrFalse` published in address request schemas but refused by the server | frontend → backend | BUG | RESOLVED | 2026-10-11 |
| [B-001](threads/B-001-plan-21-contract-changes.md) | Contract changes of core plan 21 — run `pnpm gen:api` | backend → frontend | CONTRACT | RESOLVED | 2026-10-11 |
| [F-006](threads/F-006-billed-quantity-and-invoice-status.md) | Deliveries and goods receipts do not say how much has been invoiced | frontend → backend | GAP | RESOLVED | 2026-10-11 |
| [F-005](threads/F-005-payment-status-filter.md) | Invoice and direct-purchase lists cannot be filtered by payment status | frontend → backend | GAP | RESOLVED | 2026-10-11 |
| [F-004](threads/F-004-supplier-statement-opening-balance.md) | Supplier statement has no opening balance (date-filtered running balance wrong) | frontend → backend | GAP | RESOLVED | 2026-10-11 |
| [F-003](threads/F-003-session-view-no-current-flag.md) | `SessionView` cannot say which session is the caller's own | frontend → backend | GAP | RESOLVED | 2026-10-11 |
| [F-002](threads/F-002-me-organization-timezone-currency.md) | `/me.organization` lacks `timezone` and `baseCurrency` | frontend → backend | GAP | RESOLVED | 2026-10-11 |
| [F-001](threads/F-001-account-balance-asof-nullable.md) | `AccountBalanceView.asOf` null but declared required string | frontend → backend | BUG | RESOLVED | 2026-10-11 |
| — | Earlier gaps Q-B01 … Q-B09, closed by core plans 18 and 19 (before this channel existed) | frontend → backend | GAP | RESOLVED | 2026-09-28 |

## Next free ids

`F-015` · `B-025` · `O-002`
