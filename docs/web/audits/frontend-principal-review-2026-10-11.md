# Frontend principal review — 2026-10-11

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Reviewer: principal-engineer design and code review of the whole `web/` app, done by reading the code. No servers, no e2e
runs, no clicking. Every finding below was checked by opening the file (and, for contract questions, the backend
code in `core/`). Findings I could not confirm were left out. The "Not verified" section lists what reading alone
cannot settle.

**Static gates run today:** `pnpm lint` exit 0, 0 warnings · `pnpm typecheck` exit 0 · `pnpm test` **1147 passed / 163
files** · `pnpm format:check` clean · `gen:api:check`, `gen:permissions:check` (46), `api:inventory:check` (183 ops,
spec-only 0, controller-only 0) clean · `lint:fixtures` 35/35 · `node scripts/js-budget.mjs --all` on the existing
`.next` build (23:07): every page under budget, max 268 KiB (`/sales/quick-sale`). Not run: `pnpm build`, `pnpm e2e`.

---

## 1. Verdict

**Not V1-complete and not production-grade yet. I would block on three BLOCKERs, all from one cause.** The F11 unit
picker made non-base units (cartons, dozens) enterable on orders, but nothing downstream was changed to match. The
backend stores line quantities and prices **in the base unit** and keeps `uomId` "for display only"
(`PurchaseOrderLine.java:25-27`, `GoodsReceiptLine.java:19-21`). The UI still prints base quantities next to the
*entered* unit code, the receive form sends base quantity and base cost tagged with the entered unit, and the sales
invoice bills at the rounded base-unit price. So any carton line goes wrong at the next step of its chain: the screen
shows the wrong number, stock is valued at 1/12 of cost, or the invoice is off by rounding. No test covers this. The
one e2e that touches cartons only checks that the string "CTN" appears.

Outside that, the architecture is better than most production codebases this size: lint-enforced layers, typed
org-scoped cache keys, one mutation helper, exact decimals, guard tests over every loader and mutation, a CSP with
nonces. The other weak spots:
- a session-refresh policy that signs a whole office out on a rate limit;
- stock writes (transfer, adjustment, batches) with no end-to-end test, and transfers with no test of any kind;
- pickers that load whole tables and stop working at 5 000 rows;
- no way to find a document by its number;
- a fair amount of copy-paste the project's own rule U2 forbids.

To ship I would block on B-1…B-3 and H-1…H-3. H-4…H-6 can wait for the first real customer, but not long.

Counts: **3 BLOCKER · 6 HIGH · 13 MEDIUM · 14 LOW.**

---

## 2. Feature matrix (A)

Legend: **D** done · **P** partial · **M** missing · **–** not offered by the backend. "States" = loading / empty / error /
no-permission. "Perm" = permission + scope gating on page and buttons.

| Area / object | List | Detail | Create | Edit | Lifecycle / commands | Filters / search | Perm | States |
|---|---|---|---|---|---|---|---|---|
| Auth: login, refresh, sign-out, sessions | – | – | D | – | D (end session, "this device") | – | D | D |
| Shell / home / org switch | – | D (shortcuts, due today, first-run banner) | – | – | – | – | D | D |
| Organization: company | – | D | – (super-admin create **not built**, `POST /organizations` unused) | D (If-Match) | archive/activate org **M** (unused) | – | D | D |
| Branches, warehouses | D | – (dialogs) | D | D | D archive/activate | – | D (per-row scope) | D |
| Identity: users | D | D | D | – (no PUT) | D disable/enable, password, revoke sessions, assign/revoke roles | D `q` (F-008) | D | D |
| Identity: roles | D | D | D | D | D archive | M (backend none) | D | D |
| Catalog: products | D | D (variants, conversions, price, batches) | D | D | D archive/activate | D `q` | D | D |
| Categories / units / tax codes | D | – | D | D | D (categories archive; units/tax codes have none) | – | D | D |
| Customers | D | D (addresses, contacts, interactions) | D | D | D stage commands, archive | D `q`, stage | D | D |
| Customer statement / prices / standing order | – | D | D (price, template) | D template | D pause/resume/archive, prepare drafts | D from/to | D | D |
| Suppliers (+ addresses, contacts, statement) | D | D | D | D | D archive | D `q`; statement from/to | D | D |
| Inventory: stock on hand | D | – | – | – | – | D warehouse/product/batch/empty | D | D |
| Movements | D | – | – | – | – | D | D | D (GRN rows mislabelled, M-1) |
| Reservations | D | – | – | – | – | D | D | D |
| Adjustments | – (movements cover it) | – | **P** one product per submit, product pre-selected, no e2e | – | – | – | D | D |
| Transfers | – | – | **P** no tests at all (W-049 IN_PROGRESS) | – | – | – | D | D |
| Batches | D (on product page only) | – (`GET /batches/{id}` unused) | D | – | D block/activate | include inactive | D | D |
| Purchase orders | D | **P** quantities mislabelled for non-base units (B-2) | D | – (backend none) | D approve/cancel/close (mirrors `PurchaseOrder.java`) | status only (backend has nothing else) | D | D |
| Goods receipts | D | **P** (B-2) | **P** broken for non-base units (B-1) | – | D reverse with business date | D supplier/warehouse/branch/PO/dates; invoice status **M** | D | D |
| Supplier invoices | D | D | **P** quantities mislabelled (B-2); VAT deferred | – | – | D supplier/branch/dates; payment status **M** | D | D |
| Supplier payments | D | D | D (open payables chooser) | – | – (no reversal endpoint) | D | D | D |
| Direct purchases | D | **P** (B-2) | D | – | – | D; payment status **M** | D | D |
| Sales orders | D | **P** (B-2; base unit price shown as the line price) | D (unit picker, price suggestion) | – (backend: line price only) | D confirm/cancel/close, price line | status, warehouse; **customer / number M** (backend gap, no thread) | D | D |
| Deliveries | D | **P** (B-2) | **P** mislabelled quantities (B-2) | – | D reverse | D; invoice status **M** | D | D |
| Sales invoices | D | D | **P** wrong total for non-base lines (B-3) | – | – | D; payment status **M** | D | D |
| Customer receipts | D | D | D | – | – | D | D | D |
| Quick sale | – | D (summary) | D | – | – | – | D | D (stale `occurredAt`, M-5) |
| Due deliveries | D | – | D (prepare drafts) | – | – | date | D | D |
| Accounting: chart of accounts | D (tree) | **M** (`GET /accounts/{id}` unused) | D | D | D archive/activate | status | D | D |
| Fiscal calendar | D | – (`GET /fiscal-years/{id}` unused) | D year | – | D close/reopen period | – | D | D |
| Journal | D | D | D (manual, opening balance; **party tags dropped**) | – | D reverse manual | D dates/account/type | D | D |
| Trial balance | D | – | – | – | – | year, as-of | D | D |
| Account balance | **M** (`GET /ledger/accounts/{id}/balance` unused; W-074 scope) | | | | | | | |
| Document journal | D on all 7 document pages | | | | | | | |
| Audit log | D | – | – | – | – | actor, entity type, entity id | D (super admin) | D |

**Backend endpoints with no screen** (183 operations; the rest are called): `GET /ledger/accounts/{accountId}/balance` ·
`POST /organizations` · `POST /organizations/{id}/archive` · `POST /organizations/{id}/activate` · `GET /accounts/{id}` ·
`GET /fiscal-years/{id}` · `GET /inventory/batches/{id}` · `GET /recurring-order-templates/{id}` · `GET /branches/{id}`,
`/categories/{id}`, `/tax-codes/{id}`, `/uoms/{id}`, `/warehouses/{id}` (fine: list + dialog covers them) ·
`/.well-known/jwks.json`, `/auth/*` (server-side by design). **Unused filters the backend offers:** `paymentStatus` on the
sales-invoice, supplier-invoice and direct-purchase lists, and `invoiceStatus` on the delivery and goods-receipt lists.
They are used only inside the "choose a document" steps.

**V1 gaps, with my call on each:**

| Gap | Real V1 gap? |
|---|---|
| Non-base units broken downstream (B-1…B-3) | **Yes, blocker** |
| Find a document by number; sales orders by customer (backend `q` missing, no thread) | **Yes** — daily need |
| Customer / supplier opening balances (journal form sends `customerId`/`supplierId: undefined`, `journal/schemas.ts:145-146`); opening stock one product per submit | **Yes** for go-live; needs an owner decision and backend input |
| Printable invoice / delivery challan (BACKLOG, waits on VAT) | **Yes** for a BD distributor; the owner must decide |
| "What is unpaid" lists (payment-status filter, backend ready) | **Yes**, cheap |
| Account balance / account detail (W-074 scope) | Medium; the trial balance plus the journal filtered by account is a workaround |
| Pickers capped at 5 000 rows (H-5) | **Yes** once the customer list grows |
| Reversing a sales invoice, receipt, supplier invoice or payment (no backend endpoint) | Needs an owner decision. Not "returns", but a mistaken receipt cannot be corrected today |
| Organization create/archive, batch detail page, VAT, multi-currency, reports, aging, Bangla, dark mode | Fine to defer (CLAUDE.md deferred scope or BACKLOG) |

---

## 3. Findings (most severe first)

Effort: S < ½ day · M ≈ 1–3 days · L > 3 days. **Certain** = verified on both sides of the contract. **Suspect** = mechanism
verified, impact reasoned.

### BLOCKER

| ID | Where | What | Why it matters | Fix | Effort |
|---|---|---|---|---|---|
| B-1 | `features/purchasing/receipts/schemas.ts:166-173`, `receipts/mappers.ts:63-77`; backend `GoodsReceiptService.java:181-195`, `PurchaseOrderLine.java:25-27` | The receive form pre-fills `remaining` and `unitCost`, which are **base-unit** values, and sends them with `uomId: row.uomId`, the order's **entered** unit. The backend converts again. **Certain.** | A 10-carton PO line (12 per carton, ৳100 a piece) shows "Open 120 CTN". *Receive everything open* sends 120 CTN = 1 440 pcs → `OVER_RECEIPT`, so the line cannot be received. If the user types 10 instead, the backend converts the cost too: 100/CTN = ৳8.3333/pc. Stock and GRNI are then booked at ৳1 000 instead of ৳12 000, and the supplier invoice must match that GRN cost, so AP is understated 12×. | Send the base unit's id (the product's `baseUomId`) with base quantity and cost, or convert back using the conversions. Add a unit + e2e test with a carton PO. | S–M |
| B-2 | `sales/orders/components/order-detail.tsx:150-153`, `purchasing/orders/components/order-detail.tsx:114-117`, `sales/deliveries/components/deliver-form.client.tsx:147-154`, `delivery-detail.tsx:152`, `receipt-detail.tsx:154-155`, `direct-purchase-detail.tsx:99-100`, `purchasing/invoices/components/invoice-form.client.tsx:166-172` | Every line screen prints `formatQuantity(baseQuantity, line.uomCode)`, where `uomCode` is the entered unit (`SalesOrderService.java:616-620`). The sales order also shows the base-unit `unitPrice` as "the price". `enteredQuantity`/`enteredUnitPrice` are never read (`grep`: 0 uses outside one test). **Certain.** | "2 CTN" is shown as "24 CTN @ ৳41.67". The deliver form says "Open 24 CTN". A user who types 2 delivers 2 **pieces**, and the order stays open. Supplier invoice: same mistake, billing pieces. `e2e/sales-orders.spec.ts:127-141` only asserts that "CTN" is visible, so it passes on the wrong label. | Show `enteredQuantity uomCode` (and the base equivalent) on SO lines. Show base quantity with the **base** unit code on delivery, GRN, PO and invoice lines. Ask the backend (thread) to add `enteredQuantity` and a base unit code to the PO, GRN and delivery line views. | M |
| B-3 | `sales/invoices/loaders.ts:74`, `sales/invoices/schemas.ts:152`; backend `SalesInvoiceService.java:313-329`; `decisions.md:299-304` (ADR-037) | The invoice form always sends `unitPrice` = the order line's rounded base-unit price. ADR-037 calls this "latent because the UI only enters base-unit lines (ADR-036)", but ADR-036 is superseded (F11). **Certain.** | 3 DOZEN @ ৳100 invoices 36 × 8.3333 = ৳299.9988 instead of ৳300.0000. AR and the customer statement disagree with the order. Worse: combined with B-2, a user who "corrects" the price to the per-dozen ৳100 bills 36 × 100 = ৳3 600. | Omit `unitPrice` unless the user changed it (the backend then bills the exact quote), and show `enteredUnitPrice` per entered unit. Close ADR-037. | S |

### HIGH

| ID | Where | What | Why it matters | Fix | Effort |
|---|---|---|---|---|---|
| H-1 | `lib/session/backend-auth.ts:66-67`, `proxy.ts:70-74`, `data/api/browser.ts:28-35`; backend `AuthRateLimitFilter.java:47`, `application.yaml:78` | Every non-5xx refusal of `POST /auth/refresh`, **including 429**, is "rejected". The proxy then clears the cookies, and the browser does a full load to `/login`. The backend rate-limits all `/api/v1/auth/*` at 20 per minute **per IP**. **Certain on code, thresholds estimated.** | One office behind one NAT (the normal case for a distributor) shares the bucket: a morning login rush plus refreshes trips it. Every user whose token expires in that minute is signed out, and the half-typed order is lost (rule E4). | Treat 429 (and 408) as `unavailable`. Only 400/401 with an auth code is `lost`. Add a unit test for 429. | S |
| H-2 | `features/inventory/transfers/` (0 test files), `e2e/inventory.spec.ts` (2 tests, both "page opens") | Stock transfer has no unit, component or e2e test. Adjustments (the opening-stock path), batch create/block and the movement ledger with data have no e2e. W-049/W-050/W-052 are honestly IN_PROGRESS. | These are the stock writes. The bugs found on other screens (e.g. invalid forms showing no errors under the React Compiler, HANDBOOK trap) were only caught by e2e. | Schema + component tests for transfers; one e2e: adjust in, transfer, see both movements and the balance. | M |
| H-3 | `inventory/source-document.ts:6,17`, `source-document.test.ts:6,19`; backend `GoodsReceiptService.java:223,291` (`"GRN"`) | The movement ledger maps `"GOODS_RECEIPT"`, but the backend writes `"GRN"`. Goods-receipt movements therefore show the raw text "GRN" with no link. The unit test asserts the wrong constant, so it agrees with the bug (same class as F-007). **Certain.** | The most common movement in the ledger can't be traced to its document. It also shows why `Record<string,string>` maps (M-7) are risky: nothing ties them to the backend. | Use `"GRN"`. Better: one `documentHref(type, id)` registry in `lib/url` shared by movements, reservations, journal and statements (refactor #3). | S |
| H-4 | All document lists; `generated/openapi.json` (no `q` on any document list; `/sales-orders` has only `warehouseId`/`status`) | No list can find a document by number. Sales orders cannot be filtered by customer. There is no `docs/shared` thread (rule A4). | "The customer is on the phone about INV-0421" means scrolling with Load more. That's a daily ERP need. | Open F-009 (document-number `q` on every document list, `customerId` on sales orders); add a `SearchBox` once it ships. | S (thread) + S |
| H-5 | `data/api/all-pages.ts:16-31`, `customer/customers/loaders.ts:97-122`, `catalog/products/reference.ts:66-100`, `option-picker.client.tsx:84-88` | Every order/sale form and every list with a party filter reads **all** customers or products (up to 25 sequential requests). Past 5 000 rows it fails with "There are too many to list at once". Each line's `OptionPicker` renders its own `<datalist>` holding every option. | A distributor with 5 000+ retail customers can no longer open the sales order, quick sale, or invoice/receipt filters. With 2 000 products, a 20-line order puts 40 000 `<option>` nodes in the DOM. | Thread for search endpoints (`/customers?q` exists, use it); a server-searched picker for parties; one shared datalist per form. | M |
| H-6 | `docs/web/plans/F-roadmap-complete-the-app.md:20`, `tasks/W-074-trial-balance.md:16-17,75`, `PROGRESS.md:10-13,52`, `tasks/W-025-home-page.md:81-84`, `HANDBOOK.md:84`, `web/README.md:27,61` | Docs that the code contradicts. F8 lists "account balance" as built, but it isn't (W-074 is REVIEW with that scope item missing). PROGRESS "Blocked on" lists F-001…F-006 as open while BOARD has them all RESOLVED, and the same table cell says they are resolved. PROGRESS build line says 1123 tests / e2e 95; the actual count is 1147 / ~111. PROGRESS points to the 10-10 audit as latest. W-025 says the first-run banner is not built, but `home-shortcuts.tsx:28` renders it. HANDBOOK and README say `:3000`, a port that belongs to another project; the stacks use 3001/3002. | The owner verifies against these files, and a false claim costs a review cycle (CLAUDE.md "keep tags honest"). | One docs pass: fix the five places, mark W-074 PARTIAL. | S |

### MEDIUM

| ID | Where | What / why | Fix | Effort |
|---|---|---|---|---|
| M-1 | `lib/errors/describe.ts:103-109`, `data/query/mutation.ts:52-56` | The intent key is renewed only on success. Scenario: a network error after the backend has already committed, then the user edits a field and resubmits with the same key. The backend answers `IDEMPOTENCY_KEY_CONFLICT`, the UI says "Still saving… try again", and every retry gets the same conflict. The only way out is a reload with a new key, which can create a duplicate document. | On conflict, read the created document (or say "it may already be saved — check the list") and renew the key only on explicit "save as new". | S |
| M-2 | `inventory/transfers/components/transfer-form.client.tsx:64-68`, `adjustments/components/adjustment-form.client.tsx:71-75`, `batches/components/batches-list.client.tsx:22-25` | `useQuery` (a `CursorPage`) and `useInfiniteQuery` (`InfiniteData`) share the key `batchesKeys.list(org, product, false)`. TanStack does not support that. After opening a product page, the stock forms read `pages` data as `items`, see no batches, and cannot submit a batch-tracked product within the 30 s staleTime. **Suspect on impact, certain on the collision.** | A distinct key (`batchesKeys.options(...)`) or reuse the cursor-list data. | S |
| M-3 | Measured with `difflib` on non-blank lines (pairs listed) | Copy-paste the project's own rule U2 forbids: PO form ↔ direct-purchase form **82 %** (232 lines); supplier ↔ sales invoice form 77 % (153); adjustment ↔ transfer 77 % (135); receive ↔ deliver 71 % (136); payment ↔ receipt 71 % (106); customer ↔ supplier address/contact forms, actions and lists (8 files of 80–87 lines, 20–42 differing lines each) plus `phone.ts` ×2 (identical but for the comment) and both 353-line test files; hub pages ×5 (`sales/page.tsx`, `purchasing/page.tsx`, `accounting/page.tsx` identical card markup, plus `inventory-page.tsx` and `catalog-setup-page.tsx` in a second style); document → href switches ×4; `reversalLinkOf` ×2 (L-6, still open); two loaders for `/recurring-order-templates/due` (`sales/orders/loaders.ts:63`, `templates/loaders.ts:17`). | See refactors #2, #4, #5 and #6. | L total |
| M-4 | 29 of 80 `page.tsx` contain `.map`/`.filter`; e.g. `sales/invoices/new/page.tsx` (115 lines, a two-step flow), `sales/deliveries/page.tsx:72-79`, `[org]/page.tsx:16` (business rule `"main organization"`) | Routes are not thin (S7, recipe R1 step 8). Screen composition, option shaping and decisions live where no test reaches (0 route tests). `deliveryId` is read raw (`typeof query.deliveryId === "string"`), not with `idParam()` (D6). | Move each route body into a `XxxScreen` server component in the feature, and keep the route at params → workspace → loader → screen. | M |
| M-5 | `sales/quick-sale/schemas.ts:144` (and every document form's default) | `occurredAt` defaults to the time the form was **opened**. A counter screen opened at 09:00 records its first sale, at 12:30, as 09:00. | Leave it as "now" until the user touches it, and stamp it at submit (`dirtyFields`). | S |
| M-6 | `app/(app)/[org]/inventory/page.tsx`, `catalog/page.tsx`; `inventory/server.ts:20-54` | The inventory and catalog hubs have no permission gate and no empty state: a user with no grant sees a heading over an empty grid (box 17). The inventory hub does not link to batches. `inventoryLinks` lives in `server.ts` (L-6, still open). | `NoPermission` when there are no links; move the links into the feature; one shared `HubGrid` (refactor #6). | S |
| M-7 | `sales/orders/components/sales-lines-editor.client.tsx:66-67,127,154,183,222`; `inventory/source-document.ts:5`, `accounting/journal/source-document.ts:5`, statement mappers | `const path = (name: string) => name as Path<T>` and five `as never` remove all path type-safety from the shared line editor, so a typo compiles. Source-document type maps are `Record<string,string>`, which is how the H-3 constant slipped through. | Type the editor on `FieldArrayPath`/a fixed `lines` shape; type source doc codes as a union mirrored from `SourceDocType.java` with a unit test of the full list. | M |
| M-8 | `catalog/products/components/product-unit-select.client.tsx:33-38` | A component calls `api.GET` directly with an inline query key, bypassing `queries.ts` and `keys.ts` (D5, recipe). It also makes one request per distinct product on each order form. | Move it to `products/queries.ts` + `productsKeys.conversions`. | S |
| M-9 | `sales/invoices/schemas.ts:21-26`, `purchasing/invoices/schemas.ts:20-25`, `purchasing/direct/schemas.ts:18-23` | The lists show payment status but cannot filter by it, although the backend supports `paymentStatus` (F-005). Delivery and GRN lists cannot show what is unbilled (`invoiceStatus`). So "who owes us" exists only inside the receipt chooser. | Add a `SelectFilter` for payment / invoice status to the five lists. | S |
| M-10 | `inventory/adjustments/components/adjustment-form.client.tsx:61`, `transfers/components/transfer-form.client.tsx:50-57`, `transfers/schemas.ts:25,79` | The stock forms pre-select `products[0]` and a second warehouse, and use a native `<select>` with every product (not `OptionPicker`, ADR-035). `occurredAt` is optional, and blank sends nothing (rule 9). | No default product, `OptionPicker`, `occurredAt` required. | S |
| M-11 | `lib/session/client-address.ts:13-26`; `scripts/stack.sh:106` (prod web on :3002, no reverse proxy) | `X-Forwarded-For` from the incoming request is forwarded to Spring, which trusts it from a local peer. That is safe only behind a proxy that overwrites the header (security.md §Deployment), and the `make prod` stack has none. A client can then pick a fresh rate-limit bucket per request, so login brute force is unthrottled, and the UI's password minimum is 5 characters (`identity/users/schemas.ts:18,24`; the backend has no minimum). **Suspect (deployment).** | Forward XFF only when `TRUST_PROXY=1`; open a backend thread for a password policy. | S |
| M-12 | `.github/workflows/web.yml:1-3`, `e2e/support/env.ts:6` | e2e never runs in CI, so the only integration guard is a manual run. The default e2e base URL is `:3000`, the unrelated project's port (L-4, still open). | Default to 3001; add a nightly e2e job (backend jar + Postgres service). | M |
| M-13 | `app/(app)/[org]/**/[id]/page.tsx` (23 routes, none validates the id) | `/sales/orders/abc` reaches Spring and comes back as 400 `COMMON.VALIDATION_FAILED` (`GlobalExceptionHandler.java:102-107`). The user sees "Something in the request was not accepted" with a correlation id instead of "Not found" (P-11, still partly true). | `isUuid(id) || notFound()` in a shared `loadById` helper. | S |

### LOW

| ID | Where | What | Fix |
|---|---|---|---|
| L-1 | `components/ui/dropdown-menu.tsx` (254 lines), `alert.tsx`, `separator.tsx`; `data/api/browser.ts:43` `etagOf`; `purchasing/payments/schemas.ts` `PAID_DOCUMENT_TYPES` | Dead code: no file imports them (verified by grep) (T6, P-34 class). | Delete. |
| L-2 | `app/(app)/[org]/[...section]/page.tsx`, `sidebar.client.tsx:50`, all `ready: true` | The placeholder route and the "soon" badge are dead: every menu entry is ready. | Delete the catch-all and `ready`. |
| L-3 | `app/(app)/[org]/purchasing/page.tsx:26` | Renders "You don't have access to **accessing purchasing**." | `what="purchasing"`. |
| L-4 | `supplier/suppliers/components/supplier-detail.tsx:118-125`, `schemas.ts:73` | `website` is free text used as `href`: "acme.com.bd" becomes a relative link. `javascript:` is blocked by React 19 and the CSP, but it is not validated anywhere, backend included. | Require `http(s)://` in the schema. |
| L-5 | `catalog/products/schemas.ts:48`, `add-conversion-form.client.tsx:24`, `receive-form.client.tsx:78`, `deliver-form.client.tsx:71` | `Number(v) > 0` on decimal strings (only for positivity checks, so harmless), against rule U4/H7. `netWeight`/`reorderPoint` accept unlimited decimals. | `compareDecimals`, scale-bounded regex. |
| L-6 | `identity/roles/loaders.ts:47-52` | `loadActiveRoles` reads one page of `limit: 100`, so roles beyond 100 are silently cut (P-13 class). | `allPages`. |
| L-7 | `sales/statement/mappers.ts:13-14` | An orphan JSDoc stacked on another one: a comment that describes nothing. | Delete. |
| L-8 | `docs/web/architecture/component-design.md` §5 | The catalog omits `SelectFilter`, `StatementTable`, `FilterBar`, `DateFilter`, `AddressFields`, `ContactFields` and `ProductUnitSelect` (each grep count 0). | Add them. |
| L-9 | `coding-standards.md` R1 / ADR-034 vs `scripts/js-budget.mjs:21` | The docs state page-specific caps (40/60/80/120). The script enforces totals (240/280/300/320) that are ~10–40 KiB looser than ADR-034's own totals table. | Pick one metric and update the ADR. |
| L-10 | `components/ui/*.tsx` import `cn` from `"cn"`; the rest use `@/lib/cn` | Two import paths for one helper. | One. |
| L-11 | `identity/roles/permissions.ts` (320 lines) | Hand-copies descriptions the generator already has (`generated/permissions.ts` JSDoc). It is guarded by a count test. | Generate a descriptions map. |
| L-12 | `catalog/products/components/products-table.test.tsx:13`, `suppliers-table.test.tsx:13` | They mock their own `../queries`, which skips the mapper. | Mock `@/data/api/browser` only (Q2). |
| L-13 | `data/api/attempt.ts:25`, `browser.ts:34` | `redirect("/login")` without `next`; the browser keeps only `pathname`, so filters are lost on re-login. | Keep the search string. |
| L-14 | `inventory/stock/components/stock-balances-list.client.tsx:52-56` | Quantities have no unit (the view has no uom code). W-052's acceptance says "no client arithmetic", but `available` is computed (exactly). | Thread for `uomCode`; reword the acceptance. |

---

## 4. Top 10 refactors, by payoff

1. **One unit-of-measure model for document lines** (fixes B-1…B-3). Decide that the UI shows `entered qty + unit` and
   sends either entered values with the entered `uomId` (create) or base values with the base `uomId` (follow-up
   documents). Put it in one tested helper used by all seven line screens. Pair it with a backend thread for
   `enteredQuantity` / base unit code on the PO, GRN and delivery line views.
2. **Promote the line editors to `components/patterns`** (U2: 4 uses). Make a free-lines editor for PO, direct
   purchase, sales and quick sale, and a "lines from a source document" editor for receive, deliver and both invoice
   forms. Removes ~600 duplicated lines and closes the `as never` holes (M-7).
3. **`lib/url/document-href.ts`**: one typed registry of document type → label and route, used by movements,
   reservations, the journal, both statements and `reversalLinkOf`. Kills H-3's bug class.
4. **`features/<area>/<object>/components/*-screen.tsx` for every fat route** (M-4). Routes become 15 lines, and screens
   become component-testable.
5. **A shared party-subresource kit** (address/contact form, actions, list), parameterized by keys and mutations, used
   by customer and supplier (P-35, still open). Also move `phone.ts` to `domain/`.
6. **`HubGrid` pattern** for the five hub pages, with a built-in empty / no-permission state (M-6).
7. **Server-searched party picker** (`/customers?q`, `/products?q`) replacing `allPages` for parties and products, with
   one shared `<datalist>` per form (H-5).
8. **Session policy table**: map refresh outcomes (`429/408/5xx/network` → keep the session; `401/400 auth` → end
   it), and keep form state on a forced sign-in (save a draft to memory before navigating) (H-1).
9. **A `ListScreen` frame** (error → `ErrorState`, empty → `EmptyState`, `LoadMoreFooter`) under the 24
   `*-table.client.tsx`. Each repeats ~30 lines of the same scaffolding. This is not a universal table: columns stay
   per object, which respects U2/H3.
10. **Typed backend enums for string codes** (`SourceDocType`, statement document types) as unions checked by a test
    against the Java constants, plus a `pnpm` check that greps `core/` for them (as `api:inventory` already does for
    controllers).

---

## 5. What is genuinely good (preserve it)

- **Boundaries are machine-enforced and honest.** ESLint zones mirror the backend module map
  (`features.config.mjs`). Lint is 0 warnings, there are no `any`, no `ts-ignore` and one justified `eslint-disable`
  (`browser.ts:33`), and 35 lint fixtures prove each rule fires.
- **Money and time are exact.** `domain/decimal.ts` uses BigInt with backend scales and HALF_UP `lineTotal`. `Intl` is
  fed decimal strings, `parseFloat`/`toFixed` appear nowhere, and the org-timezone helpers include a DST refinement
  (`datetime.ts:72-85`).
- **One write path.** `useApiMutation` requires `invalidates`, keeps one intent key per open form, never retries, and
  `useSubmitForm` ignores double submits. The backend's claim rollback makes "same key after a refusal" safe (checked
  in `IdempotencyGuardImpl.java`).
- **Guard tests that fail on omission.** `org-scope.test.ts` and the guard cover every detail loader;
  `mutation-invalidation.test.ts` builds all ~94 hooks and checks org-scoped keys and the document chain.
- **Error model.** `attempt()` turns expected failures into values, `describe()` gives one recovery table, and
  "not found" and "not yours" read the same.
- **Security plumbing.** httpOnly cookies, a single-flight refresh with a grace window, a proxy path allowlist that
  blocks `/auth` and dot segments, same-origin checks on every write, correlation ids both ways, abort on client leave,
  a nonce CSP with `strict-dynamic` and `frame-ancestors 'none'`, a redacted client error sink, and no secrets in
  committed files (`git grep` clean apart from test fixtures).
- **Status mirrors** are exhaustive `never` switches that cite the Java class and match it (checked against
  `PurchaseOrder.java:105-136`).
- **Generated contract with drift checks**: OpenAPI types, the 46 permissions and the API inventory, cross-checked
  against controllers.
- **Clean hygiene:** no TODO/FIXME, no `console.log`, no `.only`/`.skip`, and only two sleeps (in the CSP e2e).

---

## 6. Not verified (reading cannot settle these)

- Runtime behaviour of B-2/B-3 in a browser (the logic is certain from both codebases; no carton document was
  created). The exact rate-limit tipping point for H-1 in a real office.
- That `notFound()` answers HTTP 404 rather than 200 after streaming starts (old L-7).
- Accessibility beyond grep: screen-reader output of `OptionPicker` (`role="combobox"` with `aria-expanded` always
  false), focus trapping in Base UI dialogs, contrast. Layout at 390 px.
- The `pnpm build` route sizes for the current tree (the budget was read from a build made at 23:07), and e2e
  pass/fail today.
- Whether `secure` cookies break on the `make prod` stack when it is reached over plain HTTP from another machine.
- The backend's credit-limit and customer-statement treatment of party-tagged journal lines (relevant to the
  opening-balance gap).

## Already known (re-verified)

- P-11: still partly true (M-13).
- P-22 / W-049: still true (H-2).
- P-34: the old items are gone, but new dead code exists (L-1).
- P-35: still true; `AddressFields`/`ContactFields` are shared, but the forms, actions and lists are not (M-3).
- P-36: partly fixed; constants exist but are typed as `Record<string,string>` (M-7).
- P-38: the budget script exists; there has been no accessibility pass.
- M-3 (10-11): **escalated to B-3**.
- L-4: still true (M-12). L-5: placeholder wording fixed, but the route is dead (L-2). L-6: still true (M-3, M-6).
  L-7: not verified.
- Fixed since: H-1/H-2/H-3/H-4, M-1, M-2 (entry side only), M-4…M-8, P-19, P-21, P-24 (F-008), P-25, P-26 (banner
  built), the direct-purchase lint warning.

---

## 7. Fix log (2026-10-12)

| Finding | Status | What was done |
|---|---|---|
| B-1 receive carton line | **FIXED** | The receive form shows and sends the product's base unit (`loadBaseUnitsOf`); unit test + e2e `units-flow.spec.ts` (10 cartons received as 120 pieces, accepted). |
| B-2 wrong unit on every line screen | **FIXED** | Sales order shows entered qty + price with the base quantity beside it; PO, GRN, delivery, direct purchase, both invoice forms and the deliver form label quantities with the base unit (`domain/units.ts`, `loadBaseUnitCodes`); e2e asserts "2 CTN / = 24 pcs" and "24 pcs" on delivery. |
| B-3 invoice off by rounding | **FIXED** | An unchanged price is not sent (backend bills the exact quote); a changed price is. ADR-037 updated; unit + component + e2e (exactly ৳1,000.00). |
| H-1 429 signs everyone out | **FIXED** | 429/408 on refresh are "unavailable"; test. |
| H-2 stock writes untested | **FIXED** | Transfer schema tests, adjustment date/product tests, e2e `stock-moves.spec.ts` (adjust in, refused transfer, transfer, ledger, per-warehouse balance). Transfer component test not added. |
| H-3 "GRN" movements | **FIXED** | `GRN` in the movement map; test uses the backend's constant. |
| H-4 find by number | **THREAD** | F-009 opened; UI follows when the backend ships it. |
| H-5 pickers read whole tables | **FIXED** (2026-10-17) | Server-searched pickers for customers, suppliers and products (`SearchPicker`, ADR-043); the whole-table loaders are gone and a test keeps them gone. |
| H-6 docs contradict code | **FIXED** | PROGRESS, W-074 (PARTIAL), W-025, ports in HANDBOOK/README, component catalog. |
| M-1 idempotency dead end | **FIXED** | Message says "may already be saved — check the list"; the key moves on after a conflict; test. |
| M-2 batches cache key | **FIXED** | `batchesKeys.options`. |
| M-3 duplication | **PARTIAL** | `HubGrid` (5 hubs), `AddressFields`/`ContactFields`. Forms ↔ forms, line editors, list tables: open. |
| M-4 fat routes | **OPEN** | Screens still compose in routes. |
| M-5 `occurredAt` at open | **FIXED 2026-10-17** | `useSubmitForm({ stampNow })` takes the moment at Save; a gate test fails any form with a "now" default that does not use it (ADR-045) |
| M-6 hub gating | **FIXED** | `HubGrid` says "no access" when the user may open nothing. |
| M-7 `as never` / string maps | **OPEN** | Statement document types are constants now (P-36); the line editor's path casts remain. |
| M-8 component calls the API | **FIXED** | `productsKeys.conversions` + `fetchProductConversions`. |
| M-9 payment / invoicing filters | **FIXED** | Payment on the three invoice lists; invoicing on deliveries and receipts; e2e. |
| M-10 stock forms | **PARTIAL** | No pre-selected product, date required. Still a native product `<select>` (not `OptionPicker`). |
| M-11 forwarded address | **FIXED** | `TRUST_PROXY` (off in `env/web.prod.env`); password policy → thread F-011. |
| M-12 CI e2e / default URL | **FIXED** | Default 3001; `.github/workflows/web-e2e.yml` (nightly + manual; not yet run on GitHub). |
| M-13 ids in the address | **FIXED** | `isUuid(id) || notFound()` in the 23 detail routes; e2e. |
| L-1 dead code | **FIXED** | `dropdown-menu`, `alert`, `separator`, `etagOf`, `PAID_DOCUMENT_TYPES` deleted. |
| L-2 placeholder route | **FIXED** | Catch-all and `ready` flag removed; a test checks every menu href has a page. |
| L-3 "accessing purchasing" | **FIXED** | |
| L-4 website link | **FIXED** | Must start with http(s)://. |
| L-6 roles beyond 100 | **FIXED** | `allPages`. |
| L-7 orphan comment | **FIXED** | |
| L-8 catalog of components | **FIXED** | |
| L-10 two `cn` imports | **FIXED** | |
| L-14 stock units | **THREAD** | F-010. |
| L-5, L-9, L-11, L-12, L-13 | **OPEN** | |

Not in the review's table but raised by it and still open: opening-balance journal lines drop their customer/supplier
tags; (built since: opening stock sheet, account detail / balance screen, printable documents — 2026-10-17;) reversing a sales invoice, customer receipt, supplier invoice or payment (no backend endpoint).
