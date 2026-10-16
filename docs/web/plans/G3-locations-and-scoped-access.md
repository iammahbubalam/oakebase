# Plan G3 — adopt locations, org units and scoped access (core plans 25–28)

**Status: IN PROGRESS 2026-10-16 — owner said "go" (and chose to fold G2 into G3 in place). All ten slices are built and committed (see §12–§21).**
Supersedes G2 (`G2-stock-points-adoption.md`). Sources: board threads B-003 (final contract), B-004, B-005, B-006, B-007;
`docs/shared/ACCESS-AND-BUSINESS-GUIDE.md` (the specification, cited below as **Guide §n**);
`docs/shared/WEB-ADOPTION-CHECKLIST.md` (cited as **Checklist §n**); the generated catalogs
`docs/core/api/permission-catalog.md` and `error-catalog.md` (they win over any prose).
Rules: `architecture/coding-standards.md` (cited as S1–S9, C1–C6, D1–D8, W1–W8, E1–E5, P1–P6, U1–U6, T1–T6, R1–R3, Q1–Q5).

---

## 0. In one page

The backend replaced branches, warehouses and "stock points" with **locations** (where things are, with switchable
capabilities `HOLD_STOCK`, `SELL`, `RECEIVE`) and optional **org units** (who is responsible; nested). Permissions are granted at
`ORGANIZATION | ORG_UNIT | LOCATION` and a grant covers everything beneath it. The web still speaks the old model, so after
regenerating the API it has **146 compile errors** (§1). This plan moves the web over once, in ten ordered slices, and rebuilds the
one piece that decides who sees what — `domain/access.ts` — as a small, pure, heavily tested module that everything else calls.

Three decisions carry the design (all argued in §3–§4):

1. **One `can()`**, in `domain/access.ts`, that walks the container chain _location → parent locations → effective org unit → parent
   org units → organization_ and answers `yes | no | unknown`; the UI offers an action unless the answer is `no` (Guide §3.7 step 5).
2. **The structure is loaded per request, only when the answer needs it** — never cached across requests (D8), never in the browser.
   A super admin or an organization-wide holder needs none; a person with only org-unit/location grants gets two small lists.
   Because `/me` and the structure are read on every request, a revoked grant disappears on the next navigation; a focus refresh and
   a "refresh once on an unexpected 403/404" rule close the remaining gap (Guide §3.2).
3. **Capabilities, never kinds.** Selling, receiving and holding stock are gated by `capabilities` from the location; `typeCode` and
   `kind` are display text only (Guide §2, backend rule 20). Where only the capability is missing the action is **disabled with an
   explanation**, not hidden (Guide §3.3).

---

## 1. Facts I verified (commands and what they printed)

| Fact                                                                                                                                                        | Evidence                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| ----------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Backend contract regenerated from the backend at HEAD `8c62ccc` (jar built from a clean git worktree, run on a throwaway database `oakebase_g3`, port 8090) | `GET /v3/api-docs` → `openapi.json`; `/locations`, `/org-units`, `/location-types`, `/stock-counts`, `/inventory/locations` and `/inventory/locations/{id}/settings` present (19 paths); **no** `/branches`, `/warehouses`, `/stock-points` remain                                                                                                                                                                                                                                              |
| Permissions: 51                                                                                                                                             | `node scripts/gen-permissions.mjs` → `Wrote src/generated/permissions.ts (51 permissions)` — equals the guide's "51 permissions in 9 modules" (Guide §3.4)                                                                                                                                                                                                                                                                                                                                      |
| **Compile errors after the regeneration, on the committed tree (HEAD, no G2 work): 146**                                                                    | `tsc --noEmit` in a worktree of HEAD with the regenerated `schema.d.ts`: 146 errors in 76 files (33 in `src/app/`, 5 in `identity/roles/permissions.ts`, 4+4 in the branch and warehouse loaders/mutations, 2 in `e2e/support/backend.ts`, the rest one or two per mapper/schema/test)                                                                                                                                                                                                          |
| Old-model references (committed tree, `git grep` at HEAD, non-generated `.ts/.tsx`)                                                                         | `branchId` 161 · `warehouseId` 243 · `BRANCH` 40 · `WAREHOUSE` 61 · `/branches` 10 · `/warehouses` 11 · `locationId` 0 · `ORG_UNIT` 0 · `orgUnit` 0                                                                                                                                                                                                                                                                                                                                             |
| Old-model references (working tree with the G2 work)                                                                                                        | `branchId` 175 · `warehouseId` 126 · `stockPoint\|StockPoint` 277 · `BRANCH` 53 · `WAREHOUSE` 71 · `/stock-points` 17 · `locationId` 0 — the backend's own scan (207 / 126 / 178) was taken at another moment of the same tree                                                                                                                                                                                                                                                                  |
| `/me` carries what `can()` needs                                                                                                                            | `MeView`: `superAdmin`, `organization{id,code,name,timezone,baseCurrency}`, `grants[{permission, scopeType: ORGANIZATION\|ORG_UNIT\|LOCATION, scopeId}]`, flat `permissions[]`                                                                                                                                                                                                                                                                                                                  |
| The structure lists carry the chain                                                                                                                         | `LocationView`: `parentLocationId`, `effectiveOrgUnitId` (already resolved by the server), `operatedByOrgUnitId`, `usage` (`INTERNAL\|TRANSIT`), `typeCode`, `capabilities[]`, `version`. `OrgUnitView`: `parentOrgUnitId`, `kind`, `version`                                                                                                                                                                                                                                                   |
| Documents name their place                                                                                                                                  | sales order / delivery / sales invoice / customer receipt / template: `locationId` + `locationCode` + `orgUnitId`; goods receipt / direct purchase / stock count / transfer: `location` (or `from`/`to`) as `LocationRef{id,code,name}`; stock movement, balance, reservation: `locationId` only (**no code, no name**)                                                                                                                                                                         |
| Documents do **not** carry `capabilities`                                                                                                                   | so the per-record "can this place sell/receive?" must come from the structure list (needs `ORGANIZATION.LOCATION_READ`)                                                                                                                                                                                                                                                                                                                                                                         |
| Inventory balances, movements and reservations require one `locationId`                                                                                     | `parameters`: `locationId` required on all three (no "everything I reach" list)                                                                                                                                                                                                                                                                                                                                                                                                                 |
| Document lists no longer need organization-wide READ                                                                                                        | `GET /sales-orders`, `/deliveries`, `/goods-receipts`, `/journal-entries`… take optional `locationId`, `orgUnitId` (B-003 25e)                                                                                                                                                                                                                                                                                                                                                                  |
| **A person with only location grants cannot read the structure** (probe, see §10 Q-B1)                                                                      | on a fresh organization I created `probe.sell` with a role `SALES.SELL`+`SALES.READ` assigned at one location: `/me` → `grants` for that location; `GET /organizations/{id}/locations` → `200 []`; `GET /inventory/locations` → `200 []`; `GET /locations/{id}` (their own location) → `404 LOCATION.NOT_FOUND`. Without `ORGANIZATION.LOCATION_READ` the user cannot pick a place, show its name, or let `can()` walk a chain. The demo personas avoid this with the `LOOKUPS` role (Guide §5) |
| A new organization has no visible system "In transit" location                                                                                              | `GET /organizations/{id}/locations` → `[]` right after `POST /organizations` (the guide says one exists per organization). `usage: TRANSIT` is in the schema; whether the list returns it is Q-B2                                                                                                                                                                                                                                                                                               |
| The demo state file is older than the guide                                                                                                                 | `scripts/demo/.demo-state.json` lists 5 users (`demo.manager`, `demo.store`, `demo.accounts`, `demo.shop`, `demo.counter`); the guide §5 names 8 (adds `demo.region`, `demo.dc`, `admin`). A re-run of `make demo` is needed before any persona work (Q-B3)                                                                                                                                                                                                                                     |

Commands run: `git worktree add .run/wt HEAD` · `./mvnw -q -DskipTests package` (in the worktree) · `java -jar … --spring.profiles.active=dev`
with `POSTGRES_DB=oakebase_g3 SERVER_PORT=8090` · `curl /v3/api-docs` · `openapi-typescript` · `node scripts/gen-permissions.mjs` ·
`next typegen && tsc --noEmit`. I did the regeneration in the worktree so **the working tree, the G2 files and `src/generated/` here were not touched**.

---

## 2. State of the uncommitted G2 work, and what I need the owner to decide

The working tree holds the abandoned plan-23 adoption (nothing committed): **53 modified tracked files (+918/−542) excluding
`src/generated/`, 3 regenerated generated files (plan-23 contract), 1 deleted test, and 21 untracked files (1,087 lines)**.
Contents:

| Part                                                                                                                                                                   | Files | Reusable in G3?                                                                                                                                                                                     |
| ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Stock screens renamed `warehouseId → stockPointId` (stock, movements, reservations, adjustments: schemas, loaders, queries, keys, mappers, components, tests, 4 pages) | ~45   | The _shape_ yes (a place filter, the page logic); every identifier changes again (`stockPointId → locationId`)                                                                                      |
| New `features/inventory/stock-points/` (mappers, loaders, queries, keys, `StockPointOptions` component + tests)                                                        | 6     | Becomes `inventory/locations` (picker from `GET /inventory/locations`); the grouped-by-kind options component is **not** reusable (kinds are gone)                                                  |
| New transfers feature: list, detail, new, dispatch, receive, reject/cancel, keys/mappers/schemas/loaders/queries/mutations/policies                                    | ~20   | **Yes — the largest reusable piece.** The state machine mirror, the three forms, the schemas (dispatch/receive quantity rules) carry over; ends become `LocationRef`, scopes become location scopes |
| `domain/access.ts` additions (`branchScope`, `stockPointScope`, `branchesGranted`, `holdsOrganizationWide`)                                                            | 1     | **No** — deleted in G3 (Guide §7 "Do")                                                                                                                                                              |
| `sales/orders/policies.ts` branch-scoped rewrite + `sales/server.ts`                                                                                                   | 2     | The permission mapping (sell/manage/receive at the record's place) yes; the "branch-only list scope" helper no (lists no longer need it)                                                            |
| `identity/roles/permissions.ts` descriptions for the three transfer permissions                                                                                        | 1     | Yes (still correct; the catalog now also has `COUNT`, `SETTINGS_MANAGE`, location/org-unit permissions)                                                                                             |
| Regenerated `src/generated/*` for plan 23                                                                                                                              | 3     | No — replaced by the plan-25 regeneration                                                                                                                                                           |

I last ran the gates on this tree before the plan-23 work started; it was mid-slice and **not green** (typecheck had 5 errors in
`scope-policies.test.ts`; the sales forms were not converted).

**Decision needed (Q-O1).** Options:

- **(a) Park it on a local branch** (`wip/g2-stock-points`, one commit by the owner) and return `main` to a clean tree. History is kept, nothing is lost,
  and G3 starts from HEAD. **My recommendation.** The transfers feature is read from that branch when slice 4 needs it.
- (b) Commit it to `main` as-is. Honest but it puts a half-finished, obsolete adoption into `main`'s history and the tree would then need the
  big delete anyway.
- (c) Fold it into G3: leave it in the tree and let slice 1 rewrite it in place. Smallest typing, but slice 1's diff would mix "obsolete code removed"
  with "new code added" and become unreviewable.
  I will not discard, revert, stash or commit it until told.

---

## 3. Goal, scope, out of scope

**Goal.** After G3 the web app speaks the plan 25–28 contract end to end; what a person sees and the actions offered follow their grants
at the record's own place and that place's capabilities; every refusal the server can give is handled calmly and truthfully; and the
rulebook, the HANDBOOK and the task files describe the new model.

**In scope** (Checklist §3, same ten areas): the access core; locations / org units / location types / inventory settings screens; inventory
(stock, movements, reservations, adjustments, transfers); sales; purchasing; accounting (journal tags, date and period refusals); audit
(`branchId` removed); identity (scope picker, role editor from the catalog, anti-escalation refusals); stock counts (B-006); persona e2e and
parity tests; docs.

**Out of scope** (and why):

- Anything Guide §3.12 says the server cannot enforce: amount limits, "own records only", field hiding, approvals, delegation, MFA/SSO, deny rules,
  time-limited access. No UI will imply them.
- Printable documents, reports, VAT, reversing money documents, F-009/F-010/F-011 items — separate backlog.
- Server-searched pickers for 5,000+ rows (review item H-5) — it is its own plan; G3 keeps today's bounded reads.
- Editing anything in `core/` or `docs/core/`. Gaps become threads.

---

## 4. Design

### 4.1 `domain/access.ts`

**Types** (pure, no imports from features; layer `domain`, S3):

```ts
export type ScopeType = "ORGANIZATION" | "ORG_UNIT" | "LOCATION";
export type Grant = {
  permission: string;
  scopeType: ScopeType;
  scopeId: string;
};

/** The two reach-filtered lists, reduced to the edges `can()` walks. Built once per request (§5). */
export type Structure = {
  organizationId: string;
  locations: ReadonlyMap<
    string,
    { parentLocationId: string | null; effectiveOrgUnitId: string | null }
  >;
  orgUnits: ReadonlyMap<string, { parentOrgUnitId: string | null }>;
};

export type Session = {
  userId;
  displayName;
  superAdmin;
  organization;
  grants;
  /** null when it is not needed or not readable; see "unknown" below. */
  structure: Structure | null;
};

export type Target =
  | { type: "ORGANIZATION"; id: string }
  | { type: "ORG_UNIT"; id: string; organizationId: string }
  | {
      type: "LOCATION";
      id: string;
      organizationId: string;
      stampedOrgUnitId?: string | null;
    };

export type Access = "yes" | "no" | "unknown";
```

**Functions.**

- `access(session, permission, target): Access` — the one decision (algorithm below).
- `can(session, permission, target): boolean` = `access(...) !== "no"`. **Documented loudly:** "unknown" is offered, and the server answers (Guide §3.7 step 5).
- `canAnywhere(session, permission, organizationId): boolean` — meaning unchanged: super admin, or any grant of the permission in that organization (a
  location/org-unit grant counts when the organization is the user's own — `GrantView` has no organization id; staff are only granted inside their own).
- `containerChain(structure, target): ChainResult` — in `domain/access-chain.ts` (own file, S8/T5): returns `{ nodes: Set<"ORGANIZATION:id"|"ORG_UNIT:id"|"LOCATION:id">, complete: boolean }`.
  Walk: location → `parentLocationId` repeatedly (each parent's own edge), collect `effectiveOrgUnitId` of the target and of each ancestor location,
  then each collected unit → `parentOrgUnitId` repeatedly, then the organization. Depth guard 16 (backend max depth is 12, B-003/`LOCATION.TOO_DEEP`); a cycle or a
  depth overrun ⇒ `complete = false`. `complete` is also false when a location/org unit on the way is not in the structure.
- `offer(permitted: boolean, capable: boolean): Offer` — `"enabled" | "disabled-not-set-up" | "hidden"`: permission missing ⇒ hidden; permission held but capability
  missing ⇒ disabled with the location's explanation; both ⇒ enabled. Used by the sales, purchasing and inventory policies (Guide §3.3).
- `locationCan(location, capability: string): boolean` — membership test; unknown capability strings are just strings (typed `Capability = "HOLD_STOCK" | "SELL" | "RECEIVE"`
  for the known three plus `(string & {})` so a new backend value renders and never breaks a switch; display goes through a map with a typed fallback).
- **Deleted:** `warehouseScope`, `branchScope`, `stockPointScope`, `branchesGranted`, `holdsOrganizationWide`, `StockPointKind`.

**Algorithm of `access()`** (every step is a unit-test case, §4.2):

1. `session.superAdmin` ⇒ `yes` (empty `grants` is **not** "no access" — read the flag; Guide §3.5, §7).
2. Keep the grants whose `permission` equals the requested one. None ⇒ `no`.
3. Target `ORGANIZATION`: `yes` iff one of those grants is `ORGANIZATION` at that id.
4. Any other target: an `ORGANIZATION` grant at the target's `organizationId` ⇒ `yes` (decidable without the structure).
5. An exact `(scopeType, scopeId)` grant on the target itself ⇒ `yes` (decidable without the structure).
6. No remaining grant of type `ORG_UNIT`/`LOCATION` ⇒ `no` (decidable: nothing could cover it).
7. Otherwise build the chain (needs `session.structure` for the target's organization). Any remaining grant whose node is in the chain ⇒ `yes`.
   Chain `complete` ⇒ `no`. Chain incomplete (structure missing/not readable, a node absent, a malformed cycle) ⇒ `unknown`.
   A document's `stampedOrgUnitId` seeds the org-unit walk **only when the location is missing from the structure** (the server authorizes by the location's _current_
   effective unit — Q-B4).
   Never sideways, never upward: a grant at a child is never in the chain of its parent (case 6 in §4.2).

**Per-object `policies.ts` stay thin** (rule 1 of the quality bar): `canSellAt(session, location)` = `offer(access(SALES_SELL, locationTarget) !== "no", locationCan(loc,"SELL"))`;
`canReceiveGoodsAt`, `canHoldStockAt`, `canAdjustAt`, `canRequestInto`, `canDispatchFrom`, `canReceiveInto`, `canCountAt`… Each is one line over `access()`.
No component, loader or route filters `grants` inline. A lint-fixture-backed rule is added: `domain/access` internals (`session.grants`) may only be read in `domain/` and `data/session/`.

### 4.2 Unit tests for the access core (`domain/access.test.ts`, `domain/access-chain.test.ts`)

The six cases of Checklist slice 2, using the demo's shape (Region Dhaka ▸ Area Gulshan ▸ Gulshan Branch ▸ Gulshan Shop; Region Chattogram ▸ Chattogram Shop):

1. a grant at an org unit reaches a location through **two nested units** (Region Dhaka grant → Gulshan Shop);
2. a grant at a parent location covers a child location (shop → its back room);
3. a sibling location is **not** covered;
4. an organization grant covers every location and org unit of that organization, and not another organization's;
5. a super admin with **empty** grants ⇒ `yes`; a non-super-admin with empty grants ⇒ `no`;
6. a grant at a child never covers its parent (location and org unit).

Plus: right scope / wrong permission ⇒ `no`; exact location grant needs no structure; org-unit grant with `structure: null` ⇒ `unknown`; location absent from the
structure ⇒ `unknown` (and `no` when only org-level/other grants exist); effective org unit taken from the server value, not recomputed; cyclic parents terminate with
`unknown`; depth overrun; `canAnywhere` (org grant, own-org location grant, other org, super admin); `offer()` truth table; unknown capability strings;
a stamped org unit used only when the location is unknown.

**Mutation checks** (reported in each slice's close-out): remove the org-unit hop → case 1 red; replace "parent" by "child" in the walk → case 6 red; drop the
`superAdmin` line → case 5 red; drop the permission filter → the wrong-permission case red; treat `unknown` as `no` → the unknown cases red. Each is broken, shown red, restored.

**Parity test** (Checklist §5): per persona, `access()` evaluated on the persona's real `/me` and structure equals what the real API allowed/refused for the same
action (§9). This is the test that catches a client chain that disagrees with `AuthorizationServiceImpl`.

---

## 5. Data flow

```
request ─► proxy.ts (refresh token if needed)
        ─► loadWorkspace(org)         [React cache, once per request]
             ├─ GET /me                          → session{ grants, superAdmin, organization }
             ├─ GET /organizations               → organizations (switcher)          (unchanged)
             └─ structure (only if needed)       → session.structure
                  needed ⇔ !superAdmin && some grant has scopeType ORG_UNIT|LOCATION
                  GET /organizations/{id}/locations + /org-units      [Promise.all, one fetch each per request]
        ─► page loader  ─► policies.ts (pure)    → booleans / Offer passed to client leaves
```

- **Where each thing is loaded.** `data/session/get-session.ts` keeps `GET /me`. A new `data/session/structure.ts` exposes
  `loadStructureViews(organizationId)` — a `React.cache` read of the two lists through `serverApi` (so the Locations screens and `loadWorkspace` share the same
  request-scoped fetch, never two) and `buildStructure(views)` (pure, in `domain`). `loadWorkspace` returns `session` with `structure` attached.
  The pickers (`loadLocationOptions({ capability })`) reuse the same cached views and filter in the mapper.
- **Cache policy (D8: no server-side caching of Oakebase data).** The structure lives for **one request** only. It is therefore never stale, has no refresh
  trigger to get wrong and no memory to bound. The cost is two small GETs per page for scoped users only; super admins and organization-wide roles pay nothing.
  The guide's "cache per session, refresh on structure changes" (Guide §3.7.4) is satisfied more simply: nothing outlives a request.
- **When it refreshes.** (1) Every navigation or `router.refresh()` rebuilds it. (2) After any mutation that changes roles, assignments, locations or org units
  (`refresh: true` already). (3) New: a small `RefreshOnFocus` client component in the shell calls `router.refresh()` when the tab regains focus after ≥ 60 s hidden —
  so a dismissed employee's open tab loses power on the next glance (Guide §3.2 "revocation is immediate"). (4) New, one place — `data/query/mutation.ts`: a
  `403` or `404` on a write the UI offered ⇒ one calm toast ("This isn't available to you here any more. The page was refreshed.") and one `router.refresh()`;
  never retry (Guide §3.6 rule 5). Guarded so it fires once per failed action.
- **Client components never see grants.** They receive booleans / `Offer` values and minimal mapped rows (C4).
- **Incomplete chain.** When `access()` returns `unknown` the policy yields "enabled"; the write may then answer 403/404, which is handled by (4) above. The structure being
  unreadable for a location-only person is the open backend question Q-B1, because it also blocks the location picker (§1, probe).
- **403 vs 404 presentation (Guide §3.6).** Reads/by-id pages: a 404 shows "Not found, or not available to you." for every module not-found code (E5) — never "forbidden".
  Writes: 403 `COMMON.FORBIDDEN` ⇒ "You don't have permission to do this here." (never names the permission); a create that names a location may answer 403 _or_ 404 and both
  show the same sentence (Guide §3.6 rule 2).

---

## 6. Reuse and structure (required section)

**Shared blocks G3 creates or extends** (first two consumers named; U2 — a pattern is only promoted on its second real use, and each of these has two in G3):

| Block                      | Path                                                                                                                                                                                              | First two consumers                                                                |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------- |
| Access core                | `src/domain/access.ts` (rewrite), `src/domain/access-chain.ts` (new)                                                                                                                              | every `policies.ts`; `data/session/get-session.ts`                                 |
| Capability + offer helpers | `src/domain/access.ts` (`offer`, `locationCan`, `Capability`)                                                                                                                                     | `sales/orders/policies.ts`, `purchasing/receipts/policies.ts`                      |
| Structure reader           | `src/data/session/structure.ts` (new; `loadStructureViews`, cached per request)                                                                                                                   | `data/session/workspace.ts`, `organization/locations/loaders.ts`                   |
| `LocationSelect` pattern   | `src/components/patterns/location-select.tsx` (+ test): options with `code — name`, tree-indented, optionally filtered by capability, shows capability-missing options **disabled with a reason** | sales order form, goods-receipt form (then adjustments, transfers, journal, count) |
| `CapabilityNotice` pattern | `src/components/patterns/capability-notice.tsx`                                                                                                                                                   | new-order page (no sell-capable place), receive page                               |
| Domain-error messages      | `src/lib/errors/domain-messages.ts` (code → text for the codes of §7) used by `describe()`                                                                                                        | `describe()` for all not-found codes; the identity refusals                        |
| Date-refusal field map     | `src/data/forms/date-errors.ts` (`DATE_ERROR_FIELDS` for `COMMON.DATE_TOO_FAR_AHEAD/BACK`, `ACCOUNTING.PERIOD_CLOSED/NO_PERIOD_FOR_DATE`)                                                         | adjustment form, journal form (then every document form)                           |
| Stale-access handling      | `src/data/query/mutation.ts` (extend)                                                                                                                                                             | all mutations — one place                                                          |
| `RefreshOnFocus`           | `src/components/shell/refresh-on-focus.client.tsx`                                                                                                                                                | the signed-in layout (sole consumer; it is shell, not a pattern)                   |

**New objects** (each started with `pnpm new:object`, never by copying — S2):
`organization/locations`, `organization/org-units`, `organization/location-types`, `inventory/locations` (the `GET /inventory/locations` picker + `…/settings`),
`inventory/counts` (stock counts). `inventory/transfers` is rebuilt on the same generator output with the G2 shapes as reference.

**Existing blocks reused:** `FormDialog`, `LifecycleButton`, `ConfirmDialog`, `FilterBar`, `SelectFilter`, `SearchBox`, `DateRangeFilter`, `StatusBadge`,
`DetailSection`, `HubGrid`, `useCursorList`, `prefetchCursorList`, `useApiMutation`, `useSubmitForm`, `OptionPicker`, `FormField`, `CodeInput`/`FixedCode`,
`describe()`, `attempt()`, `loadWorkspace`, `orgKey`/`globalKey`.

**Deleted (in the slice that replaces each; nothing is left behind — no shim, alias, re-export or flag):**

- `features/organization/branches/`, `features/organization/warehouses/` and their routes (`app/(app)/[org]/organization/branches|warehouses`), tests, W-035/W-036/W-037 marked obsolete (slice 1 deletes; slice 2 adds the replacement screens);
- `features/inventory/stock-points/` (if G2 is folded) — replaced by `inventory/locations`;
- `domain/access.ts`: `warehouseScope`, `branchScope`, `stockPointScope`, `branchesGranted`, `holdsOrganizationWide`, `StockPointKind`;
- every `warehouseId`, `branchId`, `stockPointId`, `branchCode`, `warehouseCode`, `BRANCH`, `WAREHOUSE` in `web/src` and `web/e2e`; `costCenterId` in the journal; `allowNegativeStock` on branch/warehouse forms;
- the old transfer form and instant-transfer route (replaced by the transfer documents);
- `scope-policies.test.ts` is rewritten against the new model, not patched.

**Layer and area-import rules per slice (S3/S4).** `domain/access*` imports nothing above `domain`. `data/session/structure.ts` imports only `data`, `lib`, `domain`, `generated`.
`organization` stays a leaf area (no deps in `features.config.mjs`); `identity`, `catalog`, `inventory`, `sales`, `purchasing`, `accounting`, `audit` reach `organization` only through
`organization/server.ts` (loaders: `loadLocationOptions`, `loadLocations`, `loadOrgUnits`) and `organization/index.ts` (browser-safe types), as today. `purchasing`/`sales` import `inventory` only through
`inventory/server.ts`. No new area; `FEATURE_DEPENDENCIES` is unchanged. `LocationSelect` lives in `components/patterns` so no area imports another area's component.

---

## 7. Error codes → what the user reads

Branch on `code`, never `message` (E1). `V` = the server's own message shown verbatim (it names the location and the switch to turn on; B-003 "Final contract"); `F` = placed on a field via the object's `*_ERROR_FIELDS`; `N` = the not-found sentence.

| Code                                                                                                                                                           | HTTP    | Shown as                                                                                                                                                                                                |
| -------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| any `*_NOT_FOUND` (`LOCATION.`, `ORG_UNIT.`, `LOCATION_TYPE.`, `INVENTORY.LOCATION_`/`COUNT_`/`TRANSFER_`, `SALES.…`, `PURCHASING.…`)                          | 404     | **N** "Not found, or not available to you." — identical for "missing" and "outside your reach" (E5)                                                                                                     |
| `COMMON.FORBIDDEN`                                                                                                                                             | 403     | "You don't have permission to do this here." (no permission named) + refresh-once (§5)                                                                                                                  |
| `LOCATION.CODE_TAKEN` · `ORG_UNIT.CODE_TAKEN` · `LOCATION_TYPE.CODE_TAKEN`                                                                                     | 409     | **F** on `code`: "Another {location\|org unit\|type} here already uses this code."                                                                                                                      |
| `LOCATION.PARENT_LOOP` · `ORG_UNIT.PARENT_LOOP`                                                                                                                | 409     | **F** on `parent…`: "A place can't be put inside itself or inside one of its own sub-places."                                                                                                           |
| `LOCATION.PARENT_INACTIVE` · `ORG_UNIT.INACTIVE`                                                                                                               | 409     | **F** on `parent…`: "That place is archived. Activate it first or choose another."                                                                                                                      |
| `LOCATION.TOO_DEEP` · `ORG_UNIT.TOO_DEEP`                                                                                                                      | 409     | **F**: "Places can be nested at most 12 levels deep. Choose a parent closer to the top."                                                                                                                |
| `LOCATION.ONE_ORG_UNIT_CHOICE`                                                                                                                                 | 422     | **F** on the org-unit choice: "Choose an existing org unit or create a new one — not both."                                                                                                             |
| `LOCATION.HAS_ACTIVE_CHILDREN` · `ORG_UNIT.HAS_ACTIVE_CHILDREN` · `ORG_UNIT.OPERATES_ACTIVE_LOCATIONS` · `ORGANIZATION.HAS_ACTIVE_LOCATIONS/ORG_UNITS`         | 409     | **V** in the archive dialog                                                                                                                                                                             |
| `LOCATION.IN_USE`                                                                                                                                              | 409     | **V** (the message lists every blocker: stock, reservations, open transfers/orders, templates, delivered-not-invoiced goods) — shown whole in the archive dialog (Guide §3.10)                          |
| `LOCATION.IS_SYSTEM` · `LOCATION_TYPE.IS_SYSTEM`                                                                                                               | 409     | "This is built in and can't be changed. Create your own instead." Actions hidden for `usage: TRANSIT` locations and `organizationId: null` types                                                        |
| `INVENTORY.LOCATION_CANNOT_HOLD_STOCK` · `SALES.LOCATION_CANNOT_SELL` · `PURCHASING.LOCATION_CANNOT_RECEIVE`                                                   | 409     | **V** in the form's error area (only when a document _starts_; existing documents are never re-checked — Guide §3.3). The pickers already disable such places, so this is the backstop for a stale page |
| `INVENTORY.LOCATION_INACTIVE` · `SALES.LOCATION_INACTIVE` · `PURCHASING.LOCATION_INACTIVE` · `ACCOUNTING.LOCATION_NOT_FOUND` · `ACCOUNTING.ORG_UNIT_NOT_FOUND` | 409/422 | **F** on the place field: "That place isn't available. Choose another."                                                                                                                                 |
| `INVENTORY.SAME_LOCATION_TRANSFER`                                                                                                                             | 422     | **F** on the "to" field: "Choose two different places."                                                                                                                                                 |
| `INVENTORY.TRANSFER_NOT_REQUESTED/NOT_DISPATCHED/ALREADY_FINAL`                                                                                                | 409     | "Someone already acted on this transfer. The page was refreshed." + refresh                                                                                                                             |
| `INVENTORY.TRANSFER_OVER_DISPATCH` · `…_OVER_RECEIPT` · `…_RECEIPT_MISMATCH` · `…_LINE_NOT_FOUND`                                                              | 409/422 | **F** on the line(s), plain words (more than asked / more than sent / every sent line must be counted once)                                                                                             |
| `INVENTORY.COUNT_EMPTY`                                                                                                                                        | 422     | "Count at least one product before posting."                                                                                                                                                            |
| `INVENTORY.COUNT_NOT_DRAFT`                                                                                                                                    | 409     | "This count was already posted or cancelled." + refresh                                                                                                                                                 |
| `INVENTORY.COUNT_UNIT_COST_REQUIRED`                                                                                                                           | 422     | **F** on that line's `unitCost`: "More was found than the books hold and there is no average cost — enter a unit cost."                                                                                 |
| `INVENTORY.COUNT_LINE_INVALID`                                                                                                                                 | 422     | **F**: "A line is repeated, negative, or has a reason a count can't give."                                                                                                                              |
| `COMMON.DATE_TOO_FAR_AHEAD` · `COMMON.DATE_TOO_FAR_BACK`                                                                                                       | 422     | **F** on `occurredAt`: "That date is too far {ahead\|back} — check the year." The date is never clamped client-side (B-005)                                                                             |
| `ACCOUNTING.PERIOD_CLOSED` · `ACCOUNTING.NO_PERIOD_FOR_DATE`                                                                                                   | 422/409 | **F** on `occurredAt`: "That date falls in a closed accounting period." / "No fiscal year covers that date." (B-004)                                                                                    |
| `ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED`                                                                                                                           | 409     | **V** (names the missing role): the setup fix belongs to the accountant                                                                                                                                 |
| `ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT`                                                                                                                           | 409     | "This entry belongs to a document. Correct it with an opposite adjustment (stock) or reverse the document."                                                                                             |
| `IDENTITY.ROLE_EXCEEDS_YOUR_PERMISSIONS` (R2)                                                                                                                  | 403     | "You can only give a role whose permissions you hold at that place." (which one is not said)                                                                                                            |
| `IDENTITY.CANNOT_ASSIGN_TO_SELF` (R3)                                                                                                                          | 403     | "Another administrator has to assign this role."                                                                                                                                                        |
| `IDENTITY.PERMISSIONS_RESTRICTED` (R4)                                                                                                                         | 403     | "Only the system owner can give access-management permissions."                                                                                                                                         |
| `IDENTITY.ROLE_IN_USE` · `ASSIGNMENT_EXISTS` · `ROLE_EMPTY` · `ACCOUNT_NOT_FOUND` · `PERMISSION_UNKNOWN`                                                       | 409/422 | plain-word messages on the role/assignment dialogs                                                                                                                                                      |
| 428 `COMMON.PRECONDITION_REQUIRED`                                                                                                                             | 428     | internal bug — shows the correlation id (the client always sends `If-Match`)                                                                                                                            |
| 412 `COMMON.VERSION_CONFLICT`                                                                                                                                  | 412     | `<StaleBanner>` (existing)                                                                                                                                                                              |
| 429 `COMMON.RATE_LIMITED`                                                                                                                                      | 429     | "Too many attempts — wait {Retry-After} seconds."                                                                                                                                                       |
| 401 `COMMON.UNAUTHENTICATED` / `IDENTITY.INVALID_SESSION`                                                                                                      | 401     | existing session flow (sign in again; never retried)                                                                                                                                                    |
| unexpected (500, network)                                                                                                                                      | —       | `describe()` shows the correlation id to quote (E2)                                                                                                                                                     |

Every row has a table-driven unit test in `lib/errors/describe.test.ts` (E2). Codes missing from the generated catalog fail a drift test that reads `docs/core/api/error-catalog.md`.

---

## 8. The ten slices

Common close-out of **every** slice: `pnpm check` · `pnpm build` · `pnpm budget` · `pnpm e2e` green; self-review against the rulebook; the per-slice grep gate for
its own old terms; mutation checks for any access/policy file touched; docs updated (`PROGRESS.md`, task file, ADR in `decisions.md` for a decision); the over-budget
list (R1) and anything not built, stated; then **stop for the owner**. No commit is made unasked, and no AI attribution is ever added to a commit message.

> **One honest exception to "each ends green" — slice 1.** The regeneration is atomic: the moment the new `schema.d.ts` lands, 146 compile errors exist in every
> area at once, and nothing short of fixing them returns the build to green (a shim would break rule 3). Slice 1 is therefore worked as **two checkpoints that are red
> between them and green at the end** (1a: access core + organization + shell + identity types; 1b: inventory, sales, purchasing, accounting, audit compile fixes). The owner reviews 1a
> by its diff and the falling error count, and 1b at the green gate. Alternative if the owner prefers: no checkpoint review — slice 1 reviewed once at green. Q-O2.

### Slice 1 — Contract and access foundation (Checklist 1 + 2, plus the minimum to compile)

_Size: L (the largest; everything after it is incremental)._

**1a.** `pnpm gen:api`, `pnpm gen:permissions` committed to the tree; `domain/access.ts` + `access-chain.ts` + tests + mutation checks; `Session.structure`;
`data/session/structure.ts` and `loadWorkspace` change (+ tests: structure fetched only when needed); `get-session.ts` `Grant.scopeType`; `identity/roles/permissions.ts`
(catalog-driven descriptions, new permissions); delete `organization/branches`, `organization/warehouses` and their routes; the organization hub drops those links (it keeps the company details);
`organization/locations` and `org-units` **read** loaders and mappers (no screens yet); `e2e/support/backend.ts` rewritten for the new endpoints (`createLocation`, `createOrgUnit`, `listLocationTypes`) and a
`personas.ts` skeleton; `RefreshOnFocus`; `mutation.ts` stale-access handling; `LocationSelect` + `CapabilityNotice` patterns with tests.
Errors left after 1a: only in the 1b areas.

**1b.** Convert every remaining reference (mechanically, **no behaviour change beyond renames**): inventory screens (`locationId`), sales/purchasing forms and schemas (`locationId` in requests; `location` in responses; the basic
`LocationSelect` filtered to the capability), accounting journal types, audit entries; delete the old instant-transfer form; fix the generated-type fallout in mappers and tests.
Transfers and stock counts are _not_ rebuilt here (slices 4 and 9); their old screens are removed in the slice that replaces them, but the old transfer route is removed in 1b because its endpoint shape is gone.
Until slice 4 the Transfers menu entry is absent (a documented gap; nothing has launched).

_Hand check:_ `make dev`; sign in as `admin` → the dashboard and Catalog/Customers/Suppliers still open; Sales → New sales order shows **one** "Place" field (no branch + warehouse pair); `pnpm check`, `build`, `e2e` green; error count 146 → 0; grep gate for `BRANCH|WAREHOUSE|stockPoint|branchId|warehouseId|/branches|/warehouses|/stock-points|costCenterId` is empty outside `src/generated`.
_e2e:_ existing specs updated to the new helpers (fresh org + two locations); smoke, sales flow, purchasing flow, units flow pass unchanged in intent.

### Slice 2 — Structure screens (Checklist 3)

_Size: M._ Locations (tree + list, create/edit dialogs, capability switches with the type's defaults shown, move, archive with the verbatim `LOCATION.IN_USE` list); Org units (tree, create under a parent, move, archive); Location types
(system types read-only, company types managed); per-location inventory settings (allow negative stock, `If-Match`, ETag `"0"` handling). Container authority (Guide §3.10): the edit dialog offers structural fields only if
`access(LOCATION_MANAGE, container-of-location)` is not `no`; a location's own manager sees name/address/phone/email only. System "In transit" and system types render without actions.
Menu: one **Organization** hub card for each. _e2e:_ admin builds Region ▸ Area ▸ Branch org units and a shop with a back room; archive of a location holding stock shows the blocker list verbatim; a location manager sees the limited form (persona `demo.shop`-like role).

### Slice 3 — Inventory: stock, movements, reservations, adjustments (Checklist 4, first half)

_Size: M._ `inventory/locations` picker (`GET /inventory/locations`, only `HOLD_STOCK` places the person may see) replaces every place filter; Stock, Movements, Reservations show the picked place; names for `locationId`-only rows come
from the picker list (the movement/balance views carry no code or name — Q-B5); Adjustments name a place and map `LOCATION_CANNOT_HOLD_STOCK`, the date and period codes (B-004/B-005) at the date field; `orgUnitId` shown on movements;
`TRANSIT_LOSS` reason label. _e2e:_ adjust in at a store; a location that cannot hold stock is shown disabled in the picker; a closed-period date shows the field error.

### Slice 4 — Transfers (Checklist 4, second half)

_Size: M._ List, new (ask/send), detail with dispatch, receive, reject, cancel, and the instant transfer for administrators (it needs dispatch at the source **and** receive at the destination); the rules of §4.1 decide each
button from the correct _end_ (Guide §4): request/receive at the receiving end, dispatch/reject at the sending end, cancel = request at the receiving end. Shortage shown as "lost in transit". Reuses the G2 transfers files as a reference only.
_e2e:_ request → dispatch (short) → receive; shortage visible; a request cannot be dispatched by the requester's place; reject and cancel.

### Slice 5 — Sales (Checklist 5)

_Size: L._ Order, quick sale, standing order, delivery, invoice, receipt screens use `locationId`; the place field lists places the person may sell at; places lacking `SELL` are **disabled with the explanation** and, if there is none at all, the
"New order" entry is disabled with `CapabilityNotice` (never hidden when only the capability is missing); lists use optional `locationId`/`orgUnitId` filters (no organization-wide READ assumed; the G2 branch-only helper is not reintroduced);
detail pages show `location` + org unit; money documents read/receive at the document's place. Maps `SALES.LOCATION_CANNOT_SELL`. The unit-picker work (ADR-036) is untouched.
_e2e:_ sell at a store; try to sell where `SELL` is off (disabled + message); persona walk-through for `demo.shop`/`demo.counter` (§9).

### Slice 6 — Purchasing (Checklist 6)

_Size: M._ Goods receipt and direct purchase at a place that can `RECEIVE` (disabled with explanation otherwise); purchase orders stay organization-scoped; document lists filter by `locationId`/`orgUnitId`; maps `PURCHASING.LOCATION_CANNOT_RECEIVE`.
_e2e:_ receive at a warehouse; receive at a place without `RECEIVE`.

### Slice 7 — Accounting and audit (Checklist 7)

_Size: S–M._ Journal form/list: optional location and org unit on the entry (stamped on every line by the server), line-level tags shown, filters `locationId`/`orgUnitId`; the date/period refusals at the date field; `ENTRY_OWNED_BY_DOCUMENT` message;
audit entries lose `branchId`. _e2e:_ a manual entry tagged to a place; a future-dated entry is refused at the field.

### Slice 8 — Identity (Checklist 8)

_Size: M._ The assignment dialog's scope picker offers **organization / org unit / location** from the real trees, limited to scopes where the actor holds `ROLE_ASSIGN`; the role editor's permission list is generated from `generated/permissions.ts`
(restricted to what the actor holds); R1–R4 refusals mapped (§7); "covers N places" computed from the structure and shown as information, never a promise; user detail lists assignments with real names.
_e2e:_ assign a role at an org unit; self-assignment refused with the calm message; a role exceeding the actor's permissions refused.

### Slice 9 — Stock counts (Checklist 9, B-006)

_Size: M._ `inventory/counts`: list; new count (optional `ALL_STOCKED` prefill); the sheet (whole-sheet `PUT` with `If-Match`, uncounted ≠ zero shown distinctly, unit cost asked only when the server says so); post and cancel;
**blind count** (`bookQuantityVisible: false` ⇒ no "should be" column, no variance, no value) for callers without `ADJUST`. _e2e:_ count with a shortage and an overage; blind view as `COUNT`-only persona; second post refused.

### Slice 10 — Persona suite, parity, docs (Checklist 10 + §5)

_Size: M._ See §9 for the suites. Docs: rewrite or supersede the ~25 stale files (HANDBOOK, `architecture/auth-and-permissions.md`, `api-inventory.md`, `component-design.md`, plans D1–D5/F/G2, tasks W-035/036/037/049–052/060–062/070/075, both audits) —
stale task/plan/audit files get a "superseded by G3" header, not a rewrite; add ADR(s) to `decisions.md` (the access model, per-request structure, capability-vs-kind); close or answer B-003…B-007 with what changed.

**Final definition of done** (Checklist §5, each ticked with its command output): the grep gate · `pnpm gen:api`/`gen:permissions` current and committed · `pnpm check` · `pnpm build` · `pnpm e2e` · six `access.ts` cases + parity test · a persona e2e per §5 row with its negative case ·
no button from the flat `permissions` list (a lint fixture + a test that greps for `session.permissions`) · every code in §7 mapped · 403/404 on an offered write refreshes once · docs describe the new model · G2 marked superseded.

---

## 9. Persona and parity e2e plan

**Where the personas come from.** Q3 says each run owns its data. So `e2e/support/personas.ts` **builds the Guide §5 structure and users in each spec's own fresh organization** through the `Backend` helper
(Region Dhaka ▸ Area Gulshan ▸ Gulshan Branch with its shop; Region Chattogram with its shop; a wholesale store, a central warehouse, a distribution centre; the roles `LOOKUPS`, `STORE_MANAGER`, `COUNTER`, `STOREKEEPER`, `REGIONAL_MANAGER`, `ACCOUNTANT`
with the permissions of Guide §4). The real demo company (`make demo`) is for the owner's manual check; one smoke spec runs against it when its state file is current.

| Persona                               | Must see/do (assert)                                                                                        | Negative case (another place's id in the URL)                                                                                                                                   |
| ------------------------------------- | ----------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `admin` (super admin, empty grants)   | every menu entry; New order, Transfers, Locations, Companies; audit log                                     | — (nothing is hidden; a random uuid shows Not found)                                                                                                                            |
| `demo.manager` (wholesale store)      | sell, deliver, invoice, take money, cancel an order at the wholesale store; adjust and move stock there     | a Gulshan order id ⇒ **"Not found, or not available to you."** (no "forbidden")                                                                                                 |
| `demo.shop` (Gulshan shop)            | the same at Gulshan only; the place picker lists only Gulshan                                               | a Chattogram order id and a wholesale order id ⇒ Not found; the chart of accounts ⇒ no menu entry, direct URL ⇒ not available                                                   |
| `demo.counter` (Chattogram counter)   | quick sale + take payment; request a transfer; read stock                                                   | New transfer's "dispatch"/"adjust" absent; an order's Cancel absent; Gulshan stock page ⇒ Not found                                                                             |
| `demo.store` (central warehouse)      | adjust, request/dispatch/receive transfers, receive goods, direct purchase                                  | "New sales order" absent (no `SALES.SELL`); a sales order id ⇒ Not found                                                                                                        |
| `demo.region` (Region Dhaka org unit) | reads sales and stock and runs transfers at **every** Dhaka place including Gulshan Shop (two nested units) | Chattogram order id ⇒ Not found; sell/adjust buttons absent                                                                                                                     |
| `demo.dc` (Central DC, SELL on)       | sells at the DC's own desk                                                                                  | another place's order id ⇒ Not found; switching DC's `SELL` off (as admin) turns the New-order place **disabled with the explanation** (capability case, not a permission case) |
| `demo.accounts` (organization)        | journals, trial balance, period close, PO approve, supplier invoice/payment, customer receipts              | stock adjust and Users absent; a stock-adjustment URL ⇒ not available                                                                                                           |

Each spec also asserts: the **menu** matches `canAnywhere`; a **write the UI offered** that the server refuses (arrange by revoking the assignment in another request, then clicking) shows the one calm message and refreshes once; and **no page ever contains the words "permission" followed by a code** (a text-scan helper).

**Parity suite** (`e2e/access-parity.spec.ts`): for each persona and a fixed list of (permission, place) pairs, evaluate `access()` in the test (using that persona's real `/me` and structure from the API) and compare with the real API outcome of an
equivalent call — reads via `GET`-by-id (200 vs 404), writes via the cheapest real write in the spec's own organization (create a draft order / adjust 1 unit / request a transfer / record a count, then cleaned by archive/cancel where the document allows).
Expected: `access() === "no"` ⇔ the API refused; `unknown` never occurs for a persona holding `LOOKUPS`. A disagreement fails the build with the persona, permission and place named.

---

## 10. Open questions

**For the owner**

- **Q-O1 — what to do with the uncommitted G2 work** (§2): park on a local branch (recommended), commit as-is, or fold into G3.
- **Q-O2 — review shape of slice 1:** two checkpoints (red between, green at the end) or one review at green (§8). I recommend the checkpoints.
- **Q-O3 — start:** I propose to start the day after your "go", in the order of §8, one slice per sitting, stopping after each.
- **Q-O4 — the Organization hub between slices 1 and 2:** until slice 2 the app has no screen for locations (they are created through the API/helpers). Accept this short gap — the alternative (slice 2 first) is impossible, because the app cannot compile against the new contract until slice 1 is done.

**For the backend** (to be posted on B-007; the first is also opened as GAP F-012)

- **Q-B1 / F-012 — a person who holds permissions only at a location cannot read that location.** Evidence in §1: `GET /locations`, `GET /inventory/locations`, `GET /locations/{id}` return empty/404 without `ORGANIZATION.LOCATION_READ`.
  Consequence: no place picker, no name, no chain for `can()`. Smallest change I would accept: a location (and the units above it) is readable by anyone who holds _any_ permission at/under it, **or** `/me` returns the caller's reach as `locations[{id,code,name,capabilities,parentLocationId,effectiveOrgUnitId}]`. Until then the web relies on the `LOOKUPS` role (Guide §5) and treats `unknown` as "offer, let the server answer".
- **Q-B2 — does `GET /organizations/{id}/locations` include the system "In transit" location (`usage: TRANSIT`)?** A fresh organization returned `[]`. The web will hide `TRANSIT` from every picker and action by `usage` (backend rule 20 permits keying on `usage`).
- **Q-B3 — `make demo` state is older than the guide** (5 users vs 8 personas). Please confirm a re-run produces `demo.region`/`demo.dc`; the web does not depend on it (§9) but the owner's manual check does.
- **Q-B4 — does authorization use a location's _current_ effective org unit or the unit stamped on the document?** Guide §3.2 says current; the web walks the structure (current) and uses the stamp only as a fallback. Please confirm.
- **Q-B5 — stock balances, movements and reservations carry `locationId` but no code or name; inventory lists require one `locationId`.** The web will resolve names from the picker/structure. If that proves awkward for location-only users (Q-B1), a `location: {id, code, name}` on those views would help — not blocking.
- **Q-B6 — capability explanation.** Guide §3.3 says "disabled with the location's own explanation"; that text exists only inside the 409 after an attempt. The web will show its own sentence ("{Place} isn't set up to sell. A manager can switch this on in Locations.") before the attempt and the server's verbatim message after. Confirm that is acceptable.

**Contradictions between the guide and the generated API** (the catalogs win): none found that blocks the plan. Notes: the guide's persona table lists 8 logins while the demo state file has 5 (Q-B3); the guide says documents "name their place as `location: {id, code, name}` (sales: `locationId` + `locationCode`)" — correct, but stock movements/balances/reservations name it by id only (Q-B5); capabilities are on the structure, not on documents (§1).

---

## 11. Risks

| Risk                                                       | Mitigation                                                                                                                               |
| ---------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| Slice 1 is large and red between checkpoints               | the error count is the progress meter; checkpoints reviewable by diff; no commit until green                                             |
| Client chain disagrees with the server                     | the parity suite (§9) fails the build on any disagreement; `unknown` is conservative-open, never closed                                  |
| Location-only users cannot read the structure (Q-B1)       | open GAP; web degrades to "offer and let the server answer"                                                                              |
| Per-request structure fetch costs latency for scoped users | two small parallel GETs, only when needed; measured in slice 1 (budget: ≤ +60 ms p50 locally); can be reconsidered with the owner if not |
| JS budgets (R1) for the tree/lists/forms                   | tree rendered on the server with small client islands; report per page in `pnpm budget` at each slice                                    |
| Docs drift (25 stale files)                                | slice 10 owns them; each slice also fixes the docs of its own area                                                                       |

---

## 12. Slice 1 — what was built, how it was checked, what differs from §8

**Result.** The app compiles against the backend's final contract (HEAD `8c62ccc`, 51 permissions): compile errors **158 → 0**, the old-model grep gate
(`BRANCH|WAREHOUSE|stockPoint|StockPoint|branchId|warehouseId|/branches|/warehouses|/stock-points|costCenterId`, case-sensitive) is **empty outside `src/generated`**, and every area was converted
in one pass instead of the 1a / 1b checkpoints (the owner chose "go" without asking for the checkpoint review).

| Part          | Done                                                                                                                                                                                                                                                                                                                                                                                 |
| ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Contract      | API types + permissions regenerated; `api-inventory.md` regenerated (206 operations).                                                                                                                                                                                                                                                                                                |
| Access core   | `domain/access.ts` + `access-chain.ts`: `access()` → `yes`/`no`/`unknown`, `can()` offers unless `no`, `canAnywhere()`, `locationTarget()`, `offer()` (two keys), `locationCan()`. 22 tests incl. the six checklist cases; 8 mutation checks, all caught.                                                                                                                            |
| Structure     | `data/session/structure.ts`: locations + org units read per request, only for people with a non-organization grant, attached to the session by `loadWorkspace`; unreadable → `null` → `unknown` (offer, server answers).                                                                                                                                                             |
| Place pickers | `components/patterns/location-options.tsx` (`LocationOptions`, `soleChoiceId`); `locationChoices()` (permitted ∧ able → plain, permitted ∧ not able → disabled with the reason, not permitted → absent and unmentioned); `locationFilterOptions()` for list filters.                                                                                                                 |
| Forms         | One **Place** field everywhere a branch + warehouse pair was asked: sales order, quick sale, standing order, goods receipt, direct purchase, journal tag (optional), stock adjustment, transfers; list filters take `locationId`. Purchase orders, supplier invoices and payments lost their branch (organization-level documents).                                                  |
| Policies      | Sales, purchasing, inventory, transfers, templates rewritten on `locationTarget` (+ G2's `salesReadScope` deleted: the server's lists already return only what the caller reaches). `scope-policies.test.ts` rewritten around a store keeper / regional manager / administrator / transfer ends. Mutation checks on the new policies: all caught after two missing tests were added. |
| Quick sale    | "Paid now" is offered per chosen place (`SALES.RECEIVE` there); otherwise the sale is on account — tested.                                                                                                                                                                                                                                                                           |
| Identity      | Role-assignment dialog: ORGANIZATION / ORG_UNIT / LOCATION with tree-indented pickers; catalog UI lists all 51 permissions. (The role editor reading the catalog and R1–R4 messages are slice 8.)                                                                                                                                                                                    |
| Stale access  | `data/query/mutation.ts`: a `COMMON.FORBIDDEN` or any 404 on a write → one calm notice + one `router.refresh()`; other 403s (R2–R4), 409, 412, 422 are answers and do nothing extra. `RefreshOnFocus` in the shell (tab hidden ≥ 60 s). Both tested, mutation-checked.                                                                                                               |
| Removed       | Branches and Warehouses screens and routes, `loadBranches/loadWarehouses`, branch/warehouse permissions, their e2e tests.                                                                                                                                                                                                                                                            |
| e2e           | `Backend.createLocation(org, code, name, "STORE" \| "WAREHOUSE")`; all specs moved to it; `warehouse-staff.spec.ts` → `location-staff.spec.ts` (a person with roles at one place); `stock-moves.spec.ts` now sends and confirms a transfer.                                                                                                                                          |

**Gates (2026-10-16).** `pnpm check` ✓ · `pnpm build` ✓ · `pnpm budget` ✓ (82 pages, 0 over) · `pnpm e2e` ✓ **123 / 123** (2026-10-16, throwaway database `oakebase_g3`, backend jar from HEAD `8c62ccc`); unit tests 1 214, lint clean.

**Where it differs from §8 / §6.**

1. **`LocationSelect` pattern → `LocationOptions`.** A native `<select>` with option children does the same job with less code; the page decides the choices, the leaf renders them.
2. **Transfers menu entry stays.** G2's transfer screens (request → dispatch → receive) were kept and renamed to locations, so there is no gap until slice 4; slice 4 still owns reject/cancel/instant and their e2e.
3. **`e2e/support/personas.ts` skeleton not written** — it belongs with the persona suite (slice 10); nothing before then uses it.
4. **Journal form** carries only the optional place tag; the org-unit tag, the journal line tags and the date/period refusals are slice 7.
5. **Organization hub** has no screen for locations until slice 2 (Q-O4 accepted that gap); tests create places through the API helper.
6. **e2e ran on a throwaway database** (`oakebase_g3`, backend jar built from backend HEAD, port 8090), not the dev database: the backend edited its migrations in place, so the existing dev database needs the owner's `make fresh` before it can start again. Nothing in the dev database was touched; `oakebase_g3` is dropped after the run.

**Not built in this slice (so it is not forgotten):** Locations / Org units / Location types / inventory-settings screens (slice 2); stock-count screens (9); persona and parity e2e (10); docs rewrite of the ~25 stale files (10, each slice fixes its own area); `lib/errors` per-code wording for the new codes where the generic category text is not enough (added with the screen that raises it).

---

## 13. Slice 2 — structure screens: what was built, how it was checked

Owner instruction 2026-10-16: "finish the work" — slices now run back to back, each committed on its own, without waiting between them.

| Screen         | Route                          | What it does                                                                                                                                                                                                                                                                                                                                                                                                               |
| -------------- | ------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Locations      | `/organization/locations`      | Tree of every place the person reaches, what each can do (in words), type, responsible org unit, status. **New** (code, name, type → its switches start on, inside which place, responsible unit or "create a new unit for it", address, contact), **Edit** (the whole record, `PUT` + `If-Match`), **Archive / Activate** (the server's blocker list shown verbatim). The built-in "In transit" place carries no actions. |
| Org units      | `/organization/org-units`      | Tree; New, Add inside, Edit (rename, re-kind, move), Archive / Activate.                                                                                                                                                                                                                                                                                                                                                   |
| Location types | `/organization/location-types` | Built-in types read-only; the company's own created, edited, archived. A type only sets what a _new_ place starts able to do.                                                                                                                                                                                                                                                                                              |
| Stock rules    | `/inventory/settings`          | Places that hold stock; a dialog reads the rules when it opens and saves "allow negative stock" with the version it read as `If-Match` (`"0"` = never saved).                                                                                                                                                                                                                                                              |

**Authority (guide §3.10), decided on the server, sent to the browser as booleans.** A place's own manager edits name/address/phone/email only; moving, retyping, switching abilities and
archiving need `LOCATION_MANAGE` at the **container** (the place it sits in, else its org unit, else the organization), and a move/new place offers only destinations the person may manage.
Org units: managed at the unit's parent, else the organization. Stock rules: `SETTINGS_MANAGE` at the place's container. `containerTarget()` is the one function that knows what contains a place.

**Found while testing, fixed (access core):** (1) a grant at a _location_ can never cover an _org unit_ target — the chain walk used to answer `unknown` ("offered") for a shop manager looking at the unit above their
shop; it now answers `no`. (2) The structure used to be dropped whole when _either_ list was refused; a shop manager reads places (`LOCATION_READ`) but not org units, so each list now loads alone and a refused one is empty (a check that
needs the missing half is `unknown`, never a wrong `no`). Both have unit tests; (1) is mutation-checked.

**Menu.** The Organization entry now shows to anyone holding `ORGANIZATION.READ`, `LOCATION_READ` or `ORG_UNIT_READ` (a place manager holds no company-level permission); the page shows one card per screen the person may open.

**Checks.** Unit tests: capabilities, row building and authority matrices (administrator, super admin, shop manager, regional manager, read-only), form schemas and requests (one org-unit choice only, whole-record PUT, unknown capabilities kept off the wire),
form behaviour (type → switches, new unit fields, taken code on the field, stale warning, loop refusal, limited form), page actions per authority, stock rules dialog. e2e `structure.spec.ts`: org-unit tree built Region ▸ Area ▸ Branch; shop with a back room that inherits
the unit; taken code refused; edit; stock rule persists; archive blocked by stock shows the server's reason; a shop manager sees the limited form and no access to org units.

**Not in this slice:** moving a place by drag and drop (the Inside field does it); a count of "places covered" per org unit (slice 8 computes coverage for the role screen).

---

## 14. Slice 3 — inventory

Stock, Movements and Reservations already read one `locationId` from the stock picker (slice 1). Added here:

- **Date refusals on the date field, everywhere a business date is typed** (`data/forms/date-errors.ts`, spread into 16 form tables): `COMMON.DATE_TOO_FAR_AHEAD/BACK`, `ACCOUNTING.PERIOD_CLOSED/NO_PERIOD_FOR_DATE` — plain words, never clamped in the browser (B-004/B-005). A drift test lists the forms and fails if one lacks the four codes.
- **Adjustments:** the place list now carries each place's abilities (structure read): a place the person may adjust but that is not set up to hold stock is shown **disabled with the reason**; a person who cannot read the structure (F-012) gets the stock picker's places. `INVENTORY.LOCATION_CANNOT_HOLD_STOCK / LOCATION_INACTIVE / LOCATION_NOT_FOUND` land on the place field.
- **Movements:** an "Org unit" column (the unit stamped when the movement was recorded, by name; left out when the person cannot read org units — never ids).
- e2e: a place that cannot hold stock is disabled in the picker; a far-future date is refused on the date field (the closed-period case needs a closed fiscal period; its message path is covered by the unit tests).

---

## 15. Slice 4 — transfers

The request → send → receive screens were already in place (from G2, on locations). Here they were finished and, for the first time, tested:

- **Instant move** (`POST /inventory/transfers`): a third way in on the new-transfer form, "Move it now (both places are mine)", offered only to someone who may send from _and_ confirm arrivals at some place; one product; lands on the finished transfer.
- **Each step by the right end** (`transferActions`, unit matrix): send/refuse at the sending end, withdraw at the asking end, confirm at the receiving end; the right held at the wrong end gives nothing; finished transfers offer nothing to anyone.
- **"Someone already acted"** (`INVENTORY.TRANSFER_NOT_REQUESTED/NOT_DISPATCHED`): `useApiMutation` got an `alreadyDone` list — one calm notice and one redraw, no retry; used by dispatch, receive, refuse and withdraw.
- **Stale codes found and fixed by a new drift test** (`features/error-codes.test.ts` checks every code named in a `schemas.ts`/`mutations.ts` against `docs/core/api/error-catalog.md`): `TRANSFER_SAME_STOCK_POINT`, `STOCK_POINT_CANNOT_HOLD_STOCK` (transfers), `PURCHASING.DIRECT_PURCHASE_REQUIRES_ACTIVE_SUPPLIER`, `SALES.INVOICE_NOT_FOUND`, `SUPPLIER.PHONE_INVALID` — each had never matched anything, so the person saw a banner instead of the field.
- Shortage is shown as "lost on the way / lost in transit" on the received transfer.
- Tests: mappers, schemas (all three forms), form behaviour for each way in, detail (whose turn it is, short send, short count, refuse), mutation checks (5, all caught). e2e `transfers.spec.ts`: asked → sent short → counted short with both balances checked; refused; withdrawn; moved now.

---

## 16. Slice 5 — sales (and the shared parts purchasing reuses)

- **One place loader for every document form** (`organization/locations/loaders.ts` → `loadPlaceChoices`): the two keys (permitted ∧ able; able-but-not-permitted never shown; permitted-but-unable disabled with the reason); when the structure cannot be read (F-012) the stock picker's places stand in. Used by the sales order, quick sale, standing order, goods receipt, direct purchase and adjustment forms.
- **No place can sell / receive** → the page shows `CapabilityNotice` with the fix ("Switch selling on for a place under Organization → Locations…") instead of a dead form; never hidden when only the capability is missing.
- **Lists narrow by place and by org unit** (the unit and everything beneath it): `PlaceFilters` on the six document lists (sales orders, deliveries, invoices, customer receipts, goods receipts, direct purchases); `orgUnitId` is in each list's URL schema.
- **The responsible org unit is shown on every document** (stamped at recording; by name, only when the person can read org units).
- `SALES.LOCATION_CANNOT_SELL`/`LOCATION_INACTIVE` map to the place field (slice 1); money documents are read and received at the document's place (slice 1).
- e2e `sales-places.spec.ts`: no selling place → notice on both pages; a store that sells beside a warehouse that cannot (disabled with the reason, the store pre-chosen); the org unit shows on the order and narrows the list.

---

## 17. Slice 6 — purchasing

Receiving and direct purchases already use the shared place loader, capability notice, filters and org-unit display (§16). Purchase orders, supplier invoices and payments stay organization-level (no place). Added here: e2e `purchasing-places.spec.ts` — no receiving place → both pages say how to fix it; a warehouse that receives is chosen beside an office that cannot (disabled with the reason); goods received there show the place and the responsible org unit; the receipts list narrows by place and org unit. `Backend.createApprovedPurchaseOrder` helper.

---

## 18. Slice 7 — accounting and audit

- **Journal form:** an optional org unit beside the optional place (the server stamps both on every line); the date/period refusals land on the date field (slice 3's shared table). **Journal detail:** the lines show "place · org unit" by name when any line is tagged. **Journal list:** narrows by place and org unit (`PlaceFilters`). New source labels: Stock adjustment, Lost in transit, Opening stock — not reversible from the journal (their own documents correct them).
- **Audit entries** lost `branchId` in slice 1; nothing else changed there.
- e2e (`accounting.spec.ts`): an entry tagged to a place and an org unit shows the tag on both lines and is the only one the place/org-unit filters keep; a far-future date is refused on the date field.

---

## 19. Slice 8 — identity

- **Assignment dialog from the real trees, limited to where the person holds `ROLE_ASSIGN`** (guide R1): `buildAssignScopes` offers the organization only to someone who may assign over it; org units and locations only where `ROLE_ASSIGN` reaches them; archived places/units and the system in-transit place never. Each scope shows what it **covers today** ("North (N) — covers 2 places"): information, never a promise. A kind of scope with nothing to choose is not in the list; the form starts on the first that is. The Assign button shows to anyone with `ROLE_ASSIGN` _somewhere_ (it used to need it at the organization).
- **Role editor offers only what the person may grant** (`grantablePermissions`): everything for a super admin; otherwise only permissions they hold somewhere (R2) and never `IDENTITY.*` (R4); modules with nothing grantable are not shown; a permission already in the role stays visible.
- **R2/R3/R4 refusals in plain words** on the role field of both forms, never naming the permission: "You can only give a role whose permissions you hold at that place." · "Another administrator has to assign this role — it keeps who granted it on record." · "Only the system owner can give access-management permissions."
- e2e `access-assignments.spec.ts`: a role given at an org unit with the coverage shown and the assignment listed by name; a delegate with `ROLE_ASSIGN` is refused assigning to themselves (R3) and a role beyond their permissions (R2) without the permission being named.

---

## 20. Slice 9 — stock counts (thread B-006)

New object `inventory/counts`: list (`/inventory/counts`, filters place + status), new (`/inventory/counts/new`), detail with the sheet (`/inventory/counts/[id]`); Inventory hub card "Stock counts".

- **The sheet:** starts from what the books hold (`ALL_STOCKED`) or empty; the person types what is on the shelf. **A blank is _not counted_ (left out of the posting); `0` is "none found"** — shown and sent differently, tested at every layer. The difference is **counted − books at the count time**, computed live for display, never typed; a shortage asks for a reason (default Recount); the books' figure rides along at full scale.
- **Whole-sheet save** (`PUT …/lines`, `If-Match` = the version shown, remounts on the new version); stale (412) keeps what was typed; Post is disabled while there are unsaved changes or nothing is counted; posting and cancelling ask first; a second post is a calm "someone already acted" (`COUNT_NOT_DRAFT`).
- **Unit cost asked only when the server says so** (`COUNT_UNIT_COST_REQUIRED`: more found than the books hold, no average cost): the cost column appears then, not before.
- **Blind count** (`bookQuantityVisible: false`, i.e. no `ADJUST`): no "books say" column, no difference, no value, no summary, a banner saying why; any counted row may carry a reason; no Post button. The prefilled sheet is book information too, so without `ADJUST` at the place the sheet can only start empty (the form says so; found by reading the backend, B-006 did not say).
- **Authority:** `COUNT` at the place opens/fills/cancels; **posting needs `COUNT` and `ADJUST`** (matrix tested, mutation-checked). The place list follows the two keys (permitted to count ∧ holds stock; disabled with the reason otherwise).
- **Found by e2e:** the backend marks "no batch" with the nil UUID (never `null`) on every line of an untracked product — handled by `realBatchId` so a sheet never asks the person to name a batch that does not exist; a count's books figure is read _as of the count time_, so e2e opening stock is dated an hour earlier.
- Tests: mappers/schemas (20), sheet (13: live difference, zero ≠ blank, reason only when short, blind, save with `If-Match`, post/cancel, cost reveal, stale, add product), form, detail; 5 mutation checks, all caught. e2e `stock-counts.spec.ts`: count with a shortage and an overage then posted (stock corrected), second post refused (409), blind counter (no books figure, cannot post, adds products herself).

---

## 21. Slice 10 — persona suite, parity, docs — and the definition of done

- **`e2e/support/personas.ts`** builds the demo company's shape and people (guide §5) in a spec's own organization: Region Dhaka ▸ Area Gulshan ▸ Gulshan Branch ─ Gulshan Shop (+ back room), Dhaka Wholesale, Central Warehouse, Central DC (selling on), Region Chattogram ─ Chattogram Shop; the roles and users of `scripts/demo/load_demo.py`; a draft order and stock at every selling place.
- **`e2e/personas.spec.ts`** (13 journeys): admin, wholesale manager, Gulshan shop manager, Chattogram counter, central storekeeper, Dhaka regional manager, DC desk, accountant — each with what they must do and the **negative case** (another place's document id ⇒ "Not found, or not available to you.", never "forbidden"), the menu, and `expectNoPermissionCodes` (no page shows a permission code). The DC case switches `SELL` off as admin and shows the capability notice (a capability, not a permission).
- **`e2e/access-parity.spec.ts`**: for each of eight people and five operations at every place (`SALES.READ`, `INVENTORY.READ`, `SALES.SELL`, `INVENTORY.ADJUST`, `INVENTORY.TRANSFER_REQUEST`), `access()` on the real `/me` and structure is compared with what the API really does. Mutation-checked: breaking the org-unit chain fails it, naming the person, the permission and the place.
- **Found by the persona suite and fixed:** `/users` and `/users/roles` had no read guard (a person without `USER_READ` saw the page and then a server refusal).
- **No decision from the flat list:** `features/no-flat-permissions.test.ts` (nothing reads `session.permissions`/`me.permissions`; the `Session` type has none) — mutation-checked.
- **Docs:** `auth-and-permissions.md` rewritten for the new model; HANDBOOK vocabulary and recipe R10; ADR-039…042; 42 historical plans/tasks/audits carry a "G3 note" (kept as history), W-036/W-037 marked OBSOLETE; threads B-003…B-007 answered, F-012 updated. (Docs are **not** run through prettier — it reflows every table; the earlier slice-2 docs commit did, and this commit restores those files.)

**Definition of done (Checklist §5), with the evidence:**

| Item | Evidence |
|---|---|
| grep gate for the old vocabulary | `grep -rnE "BRANCH|WAREHOUSE|stockPoint|StockPoint|branchId|warehouseId|/branches|/warehouses|/stock-points|costCenterId" web/src` outside `generated/` → empty |
| `gen:api` / `gen:permissions` current | `pnpm check` runs both `--check` (51 permissions) |
| `pnpm check` · `build` · `budget` · `e2e` | green at the slice-10 commit (see PROGRESS "Build") |
| six `access.ts` cases + parity | `domain/access.test.ts` (24 incl. the six) · `e2e/access-parity.spec.ts` |
| a persona e2e per §5 row with its negative case | `e2e/personas.spec.ts` |
| nothing decided from the flat `permissions` | `features/no-flat-permissions.test.ts` |
| every error code named in a screen exists | `features/error-codes.test.ts` (five stale codes found and fixed) |
| 403/404 on an offered write refreshes once | `data/query/mutation.ts` + 5 tests; `alreadyDone` for "someone acted first" |
| docs describe the new model; G2 superseded | §21 above; G2 header |
