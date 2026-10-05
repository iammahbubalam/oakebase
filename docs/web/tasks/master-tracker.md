# Master tracker — the one progress table

Order is by **dependency**, not by screen: foundations (P0) → the Products reference feature (P1) → the remaining features by business flow and the performance, reliability and quality tasks (P2). Each row links to its task file; the task file is authoritative.

Status values: BACKLOG · READY · IN_PROGRESS · BLOCKED · REVIEW · DONE · DEFERRED. **READY** = every dependency is DONE. **REVIEW** = built and checked, waiting for the owner's hand check. **DONE** = checks pass **and the owner has verified it by hand**.

All Phase 1 questions are decided (`../decisions.md`, ADR-007 … ADR-027) and all Phase 1 backend gaps are closed (core plans 18 and 19), so nothing is BLOCKED on a decision or the backend.

| Tasks | READY | IN_PROGRESS | REVIEW | BACKLOG | BLOCKED | DONE |
|---|---|---|---|---|---|---|
| 86 | 0 | 0 | 48 | 38 | 0 | 0 |

| ID | Task | System | Priority | Depends on | Status | Files (first) | Tests |
|---|---|---|---|---|---|---|---|
| [W-001](W-001-formatting-baseline.md) | Formatting baseline: Prettier config and one-time format | Quality system | P0 | — | REVIEW | web/.prettierrc.json | No new tests; the existing 13 must still pass |
| [W-002](W-002-folder-restructure.md) | Move the scaffold into the approved folder layout (moves only) | Application architecture | P0 | W-001 | REVIEW | components.json | Existing tests move with their files and pass |
| [W-003](W-003-lint-boundaries.md) | Enforce the folder boundaries with ESLint | Application architecture | P0 | W-002 | REVIEW | web/eslint.config.mjs | A small script (`pnpm lint:fixtures`) runs ESLint on the … |
| [W-003b](W-003b-structure-hardening.md) | Area/object structure, manifests, `new:object` generator, remaining lint rules | Application architecture | P0 | W-003 | REVIEW | web/features.config.mjs | `pnpm lint:fixtures` (33), `pnpm new:object:check`, `registry.test.ts` |
| [W-004](W-004-readme-agents.md) | README and AGENTS.md: how to run, where things go | Application architecture | P0 | W-002 | REVIEW | web/README.md | n/a — documentation |
| [W-005](W-005-config-hardening.md) | Configuration hardening and dependency cleanup | Reliability & security | P0 | W-002 | REVIEW | next.config.ts | A unit test is not the right level; the curl check is par… |
| [W-006](W-006-error-model.md) | Error model: categories and user-facing mapping | Reliability & security | P0 | W-002 | REVIEW | src/data/api/errors.ts | Unit (pure functions) — the right level for a mapping table |
| [W-007](W-007-server-api-client.md) | Server API client (server-only) with timeouts and correlation ids | Data architecture | P0 | W-002, W-006 | REVIEW | src/data/api/server.ts | Unit with stubbed `fetch`: headers set, 401/404/500 → `Ap… |
| [W-008](W-008-proxy-route-hardening.md) | Harden the browser proxy route | Reliability & security | P0 | W-002, W-006 | REVIEW | src/app/api/backend/[...path]/route.ts | Unit tests on the pure rules; one route test with stubbed… |
| [W-009](W-009-session-refresh-proxy.md) | One refresh point: session refresh in proxy.ts | Auth & authorization | P0 | W-007, W-008 | REVIEW | src/proxy.ts | Unit: `exp` decoding, single-flight under concurrency (fa… |
| [W-010](W-010-current-user-can.md) | Current user on the server, permission constants and can(permission, scope) | Auth & authorization | P0 | W-007 | REVIEW | src/data/session/get-session.ts | Unit: `can()` table (super admin, org grant, branch grant… |
| [W-011](W-011-organization-context.md) | Organization context: resolve, switch, isolate | Auth & authorization | P0 | W-010 | REVIEW | src/data/session/resolve-organization.ts | Unit: code resolution; component test: switcher clears th… |
| [W-012](W-012-query-client-hydration.md) | Query client, key conventions and server-to-client hydration | Data architecture | P0 | W-007 | REVIEW | src/data/query/{client,keys,hydrate}.ts | Unit: key builders; a component test that hydrated data r… |
| [W-013](W-013-mutation-helper.md) | Mutation helper: Idempotency-Key per intent, If-Match, invalidation | Data architecture | P0 | W-006, W-008, W-012 | REVIEW | src/data/query/{intent-key,mutation}.ts | Component tests with a stubbed client: same key across re… |
| [W-014](W-014-cursor-list.md) | Cursor list pattern: server first page + load more | Data architecture | P0 | W-012 | REVIEW | src/data/query/cursor-list.ts | Unit: page-param logic; component test with a stubbed lis… |
| [W-015](W-015-url-state.md) | URL state: parse search parameters with a schema | Data architecture | P0 | W-002 | REVIEW | src/lib/url/search-params.ts | Unit |
| [W-016](W-016-design-tokens.md) | Design tokens and typography | Design system | P0 | W-005 | REVIEW | src/app/globals.css | n/a — visual; checked by hand |
| [W-017](W-017-form-primitives.md) | Form primitives and field wiring (incl. backend field errors) | Design system | P0 | W-006 | REVIEW | src/components/patterns/form-field.tsx | Unit: field-path mapping |
| [W-018](W-018-load-more-table.md) | Table pattern with load-more footer and all states | Design system | P0 | W-014, W-016 | REVIEW | src/components/patterns/{load-more-footer.client,table- | Component: footer states |
| [W-019](W-019-route-states.md) | Route-level states: error, not found, loading, global error, no permission | Reliability & security | P0 | W-006, W-011 | REVIEW | add the files listed in Scope | Component tests for each state component |
| [W-020](W-020-domain-formatters.md) | Formatters: money, quantity, dates in the organization's timezone | Design system | P0 | W-011 | REVIEW | src/domain/{money,quantity,datetime}.ts | Unit with fixed timezones (never the machine's) |
| [W-021](W-021-status-badges.md) | Status badges with exhaustive status meta | Design system | P0 | W-016 | REVIEW | src/domain/lifecycle-status.ts | Type-level test (`tsc`) + unit for labels |
| [W-022](W-022-confirm-dialog.md) | Confirmation dialog for irreversible business commands | Design system | P0 | W-017 | REVIEW | src/components/patterns/confirm-dialog.client.tsx | Component: focus, Escape, pending disables both buttons |
| [W-023](W-023-app-shell.md) | App shell, server-first | Application architecture | P0 | W-010, W-011, W-016 | REVIEW | src/components/shell/{sidebar,topbar,active-link,sign-o… | Component: menu filtering from a session fixture |
| [W-024](W-024-login-page.md) | Login page review | Auth & authorization | P0 | W-006, W-017 | REVIEW | src/app/(auth)/login/* | Component: states |
| [W-025](W-025-home-page.md) | Home page | Feature modules | P0 | W-023 | BACKLOG | src/app/(app)/[org]/page.tsx | Component: shortcut filtering |
| [W-026](W-026-e2e-harness.md) | End-to-end test harness against the real backend | Quality system | P0 | W-023 | REVIEW | web/playwright.config.ts | This task is the test harness |
| [W-027](W-027-products-list.md) | Products list (reference feature, part 1) | Feature modules | P1 | W-012, W-014, W-018, W-019, W-021, W-023 | REVIEW | src/app/(app)/[org]/catalog/products/{page,loading}.tsx | Unit: mapper, `productKeys` |
| [W-028](W-028-product-detail.md) | Product detail | Feature modules | P1 | W-027 | REVIEW | src/app/(app)/[org]/catalog/products/[id]/page.tsx | Unit: mapper |
| [W-029](W-029-product-create.md) | Create product | Feature modules | P1 | W-013, W-017, W-028 | REVIEW | src/app/(app)/[org]/catalog/products/new/page.tsx | Unit: schema |
| [W-030](W-030-product-edit.md) | Edit product with optimistic locking (If-Match / 412) | Feature modules | P1 | W-029 | REVIEW | src/app/(app)/[org]/catalog/products/[id]/edit/page.tsx | Component: 412 keeps values and shows the banner; payload… |
| [W-031](W-031-product-archive.md) | Archive and activate a product | Feature modules | P1 | W-022, W-028 | REVIEW | src/features/catalog/products/components/archive-product-button. | Component: 409 path |
| [W-032](W-032-product-conversions.md) | Product unit conversions | Feature modules | P1 | W-022, W-028 | REVIEW | src/features/catalog/products/components/product-conversions.tsx | Component: error mapping |
| [W-033](W-033-product-price.md) | Product selling price | Feature modules | P1 | W-020, W-028 | REVIEW | src/features/catalog/products/components/product-price.tsx | Component: 404 renders the empty case |
| [W-034](W-034-products-e2e.md) | Products end to end against the real backend | Quality system | P1 | W-026, W-027, W-033 | REVIEW | web/e2e/products.spec.ts | This task is the test |
| [W-035](W-035-company-details.md) | Company details (organization) and first-run prompt | Feature modules | P2 | W-013, W-017, W-023 | REVIEW | src/app/(app)/[org]/organization/page.tsx | Unit: mapper; component: timezone select values; field er… |
| [W-036](W-036-branches.md) | Branches | Feature modules | P2 | W-035 | REVIEW | src/app/(app)/[org]/organization/branches/** | Component: list states; mapper |
| [W-037](W-037-warehouses.md) | Warehouses | Feature modules | P2 | W-035 | REVIEW | src/app/(app)/[org]/organization/warehouses/** | Component: form; mapper |
| [W-038](W-038-units-and-tax-codes.md) | Units of measure and tax codes (global lists) | Feature modules | P2 | W-027 | REVIEW | src/app/(app)/[org]/catalog/{units,tax-codes}/** | Component: list/form |
| [W-039](W-039-categories.md) | Categories | Feature modules | P2 | W-027 | REVIEW | src/app/(app)/[org]/catalog/categories/** | Component: list/form |
| [W-040](W-040-customers.md) | Customers: list, detail, create, edit, archive, pipeline stage | Feature modules | P2 | W-015, W-027 | REVIEW | src/app/(app)/[org]/customers/** | Unit: stage → allowed commands (pure, mirrors the backend… |
| [W-041](W-041-customer-addresses-contacts.md) | Customer addresses and contacts | Feature modules | P2 | W-022, W-040 | REVIEW | src/features/customer/customers/components/{addresses,contacts}* | Component: forms |
| [W-042](W-042-customer-interactions.md) | Customer interaction timeline | Feature modules | P2 | W-020, W-040 | REVIEW | src/features/customer/customers/components/interactions* | Component: timeline states |
| [W-043](W-043-suppliers.md) | Suppliers with addresses and contacts | Feature modules | P2 | W-027, W-041 | REVIEW | src/app/(app)/[org]/suppliers/** | Component + mapper |
| [W-044](W-044-users.md) | Users: list, create, disable/enable, reset password, end sessions | Feature modules | P2 | W-027 | REVIEW | src/app/(app)/[org]/users/** | Component: forms; password field never pre-filled |
| [W-045](W-045-roles-assignments.md) | Roles and role assignments | Feature modules | P2 | W-010, W-044 | REVIEW | src/app/(app)/[org]/users/roles/** | Unit: picker grouping from the generated constants; compo… |
| [W-046](W-046-my-sessions.md) | My sessions | Feature modules | P2 | W-023 | REVIEW | src/app/(app)/[org]/account/sessions/page.tsx | Component |
| [W-047](W-047-batches.md) | Batches: list per product, create, block, activate | Feature modules | P2 | W-020, W-028 | REVIEW | src/features/inventory/** | Component; mapper |
| [W-048](W-048-stock-adjustments.md) | Stock adjustment | Feature modules | P2 | W-013, W-020, W-037, W-047 | REVIEW | src/app/(app)/[org]/inventory/adjustments/new/page.tsx | Component: reason list filtered by direction; same key on… |
| [W-048](W-048-stock-adjustments.md) | Stock adjustment | Feature modules | P2 | W-013, W-020, W-037, W-047 | BACKLOG | src/app/(app)/[org]/inventory/adjustments/new/page.tsx | Component: reason list filtered by direction; same key on… |
| [W-049](W-049-stock-transfers.md) | Stock transfer between warehouses | Feature modules | P2 | W-048 | BACKLOG | src/app/(app)/[org]/inventory/transfers/new/page.tsx | Component |
| [W-050](W-050-stock-movements.md) | Stock movement ledger | Feature modules | P2 | W-048 | BACKLOG | src/app/(app)/[org]/inventory/movements/page.tsx | Component |
| [W-051](W-051-reservations.md) | Reservations view | Feature modules | P2 | W-061 | BACKLOG | src/app/(app)/[org]/inventory/reservations/page.tsx | Component |
| [W-052](W-052-stock-on-hand.md) | Stock on hand | Feature modules | P2 | W-047 | BACKLOG | src/app/(app)/[org]/inventory/stock/page.tsx | Component |
| [W-053](W-053-purchase-orders-list-detail.md) | Purchase orders: list and detail | Feature modules | P2 | W-027, W-043 | BACKLOG | src/app/(app)/[org]/purchasing/orders/** | Unit: status → allowed commands; component |
| [W-054](W-054-purchase-order-create-commands.md) | Create a purchase order; approve, cancel, close | Feature modules | P2 | W-013, W-022, W-032, W-043, W-053 | BACKLOG | src/app/(app)/[org]/purchasing/orders/new/page.tsx | Component: line editor; same key on retry |
| [W-055](W-055-goods-receipt.md) | Goods receipt against a PO, and its reversal | Feature modules | P2 | W-047, W-054 | BACKLOG | src/app/(app)/[org]/purchasing/receipts/** | Component |
| [W-056](W-056-supplier-invoice.md) | Record a supplier invoice | Feature modules | P2 | W-055 | BACKLOG | src/app/(app)/[org]/purchasing/invoices/** | Component |
| [W-057](W-057-supplier-payment.md) | Record a supplier payment | Feature modules | P2 | W-056 | BACKLOG | src/app/(app)/[org]/purchasing/payments/** | Component |
| [W-058](W-058-direct-purchase.md) | Direct purchase (no PO) | Feature modules | P2 | W-043, W-048 | BACKLOG | src/app/(app)/[org]/purchasing/direct/** | Component |
| [W-059](W-059-supplier-statement.md) | Supplier statement | Feature modules | P2 | W-057 | BACKLOG | src/app/(app)/[org]/suppliers/[id]/statement/page.tsx | Mapper |
| [W-060](W-060-purchasing-document-lists.md) | Purchasing document lists (receipts, invoices, payments, direct purchases) | Feature modules | P2 | W-055, W-058 | BACKLOG | src/app/(app)/[org]/purchasing/* | Component |
| [W-061](W-061-sales-orders-list-detail.md) | Sales orders: list and detail | Feature modules | P2 | W-027, W-040 | BACKLOG | src/app/(app)/[org]/sales/orders/** | Unit: status × permission → commands table |
| [W-062](W-062-sales-order-create-commands.md) | Create a sales order; price lines; confirm, cancel, close | Feature modules | P2 | W-013, W-022, W-032, W-040, W-061, W-067 | BACKLOG | src/app/(app)/[org]/sales/orders/new/page.tsx | Component: key reuse; confirm error paths |
| [W-063](W-063-deliveries.md) | Deliveries: record against an order, reverse, view | Feature modules | P2 | W-062 | BACKLOG | src/app/(app)/[org]/sales/deliveries/** | Component |
| [W-064](W-064-sales-invoices.md) | Sales invoices: record against deliveries, view | Feature modules | P2 | W-063 | BACKLOG | src/app/(app)/[org]/sales/invoices/** | Component |
| [W-065](W-065-customer-receipts.md) | Customer receipts | Feature modules | P2 | W-064 | BACKLOG | src/app/(app)/[org]/sales/receipts/** | Component |
| [W-066](W-066-quick-sale.md) | Quick sale (counter) | Feature modules | P2 | W-013, W-020, W-040, W-067 | BACKLOG | src/app/(app)/[org]/sales/quick-sale/page.tsx | Component: key reuse, line entry by keyboard |
| [W-067](W-067-customer-prices.md) | Customer prices | Feature modules | P2 | W-027, W-040 | BACKLOG | src/features/sales/customer-prices/components/* | Component |
| [W-068](W-068-recurring-templates.md) | Recurring order templates and today's due deliveries | Feature modules | P2 | W-040, W-062 | BACKLOG | src/app/(app)/[org]/sales/templates/** | Unit: slot validation mirror; component: slot editor |
| [W-069](W-069-customer-statement.md) | Customer statement | Feature modules | P2 | W-065 | BACKLOG | src/app/(app)/[org]/customers/[id]/statement/page.tsx | Mapper |
| [W-070](W-070-sales-document-lists.md) | Sales document lists (deliveries, invoices, receipts) | Feature modules | P2 | W-063, W-065 | BACKLOG | src/app/(app)/[org]/sales/* | Component |
| [W-071](W-071-chart-of-accounts.md) | Chart of accounts | Feature modules | P2 | W-027 | BACKLOG | src/app/(app)/[org]/accounting/accounts/** | Unit: tree building from a flat page set |
| [W-072](W-072-fiscal-calendar.md) | Fiscal years and periods | Feature modules | P2 | W-022 | BACKLOG | src/app/(app)/[org]/accounting/fiscal-years/** | Component |
| [W-073](W-073-manual-journal.md) | Manual journal entries: post, view, reverse | Feature modules | P2 | W-013, W-022, W-071 | BACKLOG | src/app/(app)/[org]/accounting/journal/** | Component: line editor |
| [W-074](W-074-trial-balance.md) | Trial balance and account balance | Feature modules | P2 | W-071, W-072 | BACKLOG | src/app/(app)/[org]/accounting/trial-balance/page.tsx | Mapper |
| [W-075](W-075-document-journal.md) | Journal entries of a document (+ journal list when available) | Feature modules | P2 | W-055, W-058, W-063, W-065 | BACKLOG | src/features/accounting/journal/components/document-journal.tsx | Mapper |
| [W-076](W-076-audit-log.md) | Audit log (super admin) | Feature modules | P2 | W-023 | BACKLOG | src/app/(app)/[org]/audit/page.tsx | Component |
| [W-077](W-077-js-budget.md) | Client JavaScript budget check | Performance | P2 | W-001 | BACKLOG | web/scripts/js-budget.mjs | Run against the current build |
| [W-078](W-078-streaming-prefetch-review.md) | Streaming and prefetch review of the reference feature | Performance | P2 | W-034 | BACKLOG | docs/web/architecture/performance.md | n/a — measurement |
| [W-079](W-079-csp.md) | Content Security Policy | Reliability & security | P2 | W-009 | BACKLOG | src/proxy.ts | E2E: the console has no CSP errors across the Products flow |
| [W-080](W-080-client-error-reporting.md) | Client error reporting | Reliability & security | P2 | W-019 | BACKLOG | src/lib/telemetry/* | Unit: payload redaction |
| [W-081](W-081-race-tests.md) | Race-protection tests | Reliability & security | P2 | W-011, W-034, W-062 | BACKLOG | src/** | This task is the tests |
| [W-082](W-082-ci-workflow.md) | CI workflow for the web app | Quality system | P2 | W-001, W-077, W-083, W-084 | BACKLOG | .github/workflows/web.yml | The workflow itself |
| [W-083](W-083-dependency-audit.md) | Dependency audit gate | Quality system | P2 | W-001 | BACKLOG | package.json | n/a |
| [W-084](W-084-api-inventory-generator.md) | `pnpm api:inventory` — regenerate the API inventory | Quality system | P2 | W-001 | REVIEW | web/scripts/api-inventory.py | Run twice; compare |
| [W-085](W-085-business-flow-e2e.md) | Critical business flows end to end | Quality system | P2 | W-026, W-054, W-057, W-062, W-065 | BACKLOG | web/e2e/flows/*.spec.ts | This task is the tests |
