# Component design — how to build robust, configurable, reusable UI

**Status: ACCEPTED 2026-10-05.** How components, hooks and configuration are designed in `web/`, and
the reference for every shared building block. Read with `coding-standards.md` (the rules) and
`folder-structure.md` (where things go). When this file and the code disagree, the code wins — fix
this file in the same change.

---

## 1. What "configurable" means here

A configurable frontend is one where **a new business fact is one line in one place, and the
compiler finds every other place that must change.** It is _not_ a frontend of mega-components with
forty props. Oakebase gets configurability from five mechanisms, in this order of preference:

| #   | Mechanism                                                           | Example in the code                                                                                                                                                      | Adding a case costs                                                         |
| --- | ------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------- |
| 1   | **Typed tables of data** written `satisfies Record<Enum, Meta>`     | `CUSTOMER_STAGE`, `LIFECYCLE_STATUS`, `WAREHOUSE_TYPES`, `STAGE_COMMAND`, `STAGE_PATHS`, `MENU_ICONS`                                                                    | one line; a missing one is a type error                                     |
| 2   | **Pure decision functions** mirroring a backend rule                | `stageCommands(stage, archived)`, `can()`, `canManageCustomers()`, mappers                                                                                               | one `case`; the `never` check fails the build when the backend adds a value |
| 3   | **Declarative registries** read by generic code                     | `features/<area>/manifest.ts` → `registry.ts` → sidebar; `features.config.mjs` → lint + generator; `*_FILTERS` → `parseSearchParams`; `*_ERROR_FIELDS` → `useSubmitForm` | one entry; the shell/hook does not change                                   |
| 4   | **Composition** — children, slots, render props, `trigger` elements | `FormField` children `(field) => …`, `PageHeader actions`, `FormDialog` children `(close) => …`, `ConfirmDialog trigger`                                                 | nothing in the pattern; the caller composes                                 |
| 5   | **Headless hooks** that own behaviour, not markup                   | `useSubmitForm`, `useCursorList`, `useApiMutation`, `useUpdateSearchParams`                                                                                              | any markup can reuse the behaviour                                          |

Props that switch behaviour (`isEdit`, `mode="dialog"`, `variant="customer"`) are the **last**
resort, and a prop naming a business area inside a shared pattern is a defect.

### Why not a universal `<DataTable config={…}>` / `<AutoForm schema={…}>`

Rule U2/H3. Lists here differ in what matters — a product row links to its detail, a branch row
edits in a dialog with per-row scope rights, an order row shows totals and a status — and cursor
lists cannot sort or count on the client. A config object that covers all of them becomes a second
programming language with worse types and no tests. What _is_ identical (loading the first page on
the server, "Load more", empty/error states, the table primitives) is already shared:
`useCursorList`, `LoadMoreFooter`, `EmptyState`, `ErrorState`, `components/ui/table`. Each object
writes its own ~60-line table from those parts — readable top to bottom, changeable without fear.

**When to revisit:** if three lists need the same _new_ behaviour (column chooser, CSV export,
keyboard row navigation), extract that behaviour as a hook or a small pattern — not a table engine.

---

## 2. The four layers of reuse

```
route  (src/app/…/page.tsx)          params → loadWorkspace → loader → component. No logic.
  └─ feature component               one area, one object. Knows the business words.
       └─ pattern (components/patterns)   Oakebase UX, no business area. Second real use.
            └─ primitive (components/ui)  shadcn/Base UI/native. Knows nothing of Oakebase.
hooks & functions beside them:  data/** (how data moves) · domain/** (business rules, formats)
                                lib/** (URL, errors, config, session plumbing)
```

- A **primitive** has variants (`cva`) and forwards every native prop. It never imports `@/data`,
  `@/domain` or an area. One primitive per job (`Select` is the native select — ADR-032).
- A **pattern** is a proven Oakebase interaction: how we confirm, how a form fails, what an empty
  list says. It takes business _data_ (labels, nouns, consequences) as props, never business _code_.
- A **feature component** lives in `features/<area>/<object>/components/` and uses the object's own
  `mappers`, `schemas`, `mutations`, `policies`. Other areas see it only through `index.ts`.
- **Promotion rule:** a component moves down to `patterns/` on its **second real use**, and the
  change that promotes it migrates the first use too (never two ways to do one thing).
  Examples: `SearchBox` (products → customers), `DetailSection` (product → company → customer).

---

## 3. Component API rules

1. **Name by role, in Oakebase's words.** `LifecycleButton`, `StaleBanner`, `CustomerActions` — not
   `ActionButton2`, `Wrapper`, `Generic*`.
2. **Props are the smallest honest contract.** Pass mapped rows and primitives, never a whole backend
   view (rule C4). A component that needs `customer.id, code, name, stage, archived` asks for exactly
   that shape.
3. **Decide on the server, pass the answer.** Permissions arrive as booleans (`canManage`) computed
   by the object's `policies.ts` in the page; components do not receive the session.
4. **Async callbacks return a Promise** (`onConfirm: () => Promise<unknown>`, `onArchive`). The
   pattern then owns pending state, double-click protection, error toast and closing — callers
   cannot forget them.
5. **Composition over flags.** Need a different body? `children`. Need a button in the header?
   `actions`. Need to control what opens the dialog? `trigger`. Need field wiring? a render prop
   (`FormField` gives `{id, aria-*}` to whatever control you render).
6. **Text that varies is a prop with a doc comment showing a real value** (`/** "product" → "Archive product" */ noun`).
   Text that never varies lives in the pattern, so every screen says it the same way.
7. **No business enums inside patterns.** `StatusBadge` takes `{label, tone}`; the area's meta map
   decides what a stage looks like.
8. **Defaults are the common case**, documented inline (`align = "end"`, `size = "sm"`).
9. **Controlled state only when the caller needs it.** Patterns keep their own open/pending state;
   expose it only when a real caller must drive it.
10. **Accessibility is part of the API, not the caller's job.** The pattern sets roles, labels,
    `aria-describedby`, focus moves and announcements (`role="status"`, `aria-live`). Callers pass
    text; they cannot break the wiring.
11. **Server by default.** A component becomes `*.client.tsx` only for state, effects, event
    handlers or browser APIs, with `"use client"; // <why>` (rule C1). Push the client boundary to the
    smallest leaf: `CustomerDetail` is a server component; only `CustomerActions` is client.
12. **One file, one exported component**, plus its private helpers. A file you must scroll to
    understand is split by responsibility (rule T5).

---

## 4. Configuration patterns — how to write them

### 4.1 Meta map for an enum (status, type, stage)

```ts
// features/customer/customers/stage.ts
export type CustomerStage = components["schemas"]["CustomerView"]["stage"]; // from the generated types
export const CUSTOMER_STAGE = {
  LEAD: { label: "Lead", tone: "info" },
  PROSPECT: { label: "Prospect", tone: "warning" },
  CUSTOMER: { label: "Customer", tone: "success" },
  INACTIVE: { label: "Inactive", tone: "neutral" },
} as const satisfies Record<CustomerStage, StatusMeta>;
// render: <StatusBadge {...CUSTOMER_STAGE[row.stage]} />
```

The backend adds `DORMANT` → `pnpm gen:api` → this file stops compiling until it is described.
Never `switch` on an enum in JSX; never write a label string for an enum anywhere else.

### 4.2 State machine mirror (what may happen next)

```ts
export function stageCommands(
  stage: CustomerStage,
  archived: boolean,
): StageCommand[] {
  if (archived) return [];
  switch (stage) {
    case "LEAD":
      return ["qualify", "convert", "deactivate"];
    // …
    default: {
      const unknown: never = stage;
      return unknown;
    } // exhaustive
  }
}
```

A pure function, unit-tested against the backend's transition table (cite the Java class in the
comment). Buttons are rendered from it; the backend still decides and its refusal
(`…INVALID_STAGE_TRANSITION`) is handled (refresh + say so). Same shape for document status ×
permission → commands (W-061, W-053).

### 4.3 Command → endpoint table

```ts
const STAGE_PATHS = {
  qualify: "/api/v1/customers/{id}/qualify",
  // …
} as const satisfies Record<StageCommand, string>;
```

One mutation hook serves every command; adding one is a line here plus a label in `STAGE_COMMAND`.

### 4.4 URL filters

```ts
export const CUSTOMER_FILTERS = {
  q: z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(100))),
  stage: z.optional(z.enum(STAGES)),
};
// page: const filters = parseSearchParams(CUSTOMER_FILTERS, await searchParams);
```

Malformed values fall back to "unfiltered", never an error page. The parsed object feeds the
loader **and** the query key, so server and client agree on identity.

### 4.5 Backend error → field

```ts
export const CUSTOMER_ERROR_FIELDS: Record<
  string,
  FieldErrorRule<CustomerFormValues>
> = {
  "CUSTOMER.CODE_TAKEN": {
    field: "code",
    message: "Another customer in this organization already uses this code.",
  },
};
```

Wording from `docs/core/api/error-catalog.md`. `useSubmitForm` places it, focuses the field, keeps
the user's input.

### 4.6 Menu entry

```ts
// features/<area>/manifest.ts
menuEntry({
  href: "/customers",
  label: "Customers",
  icon: "customers",
  permission: "CUSTOMER.READ",
  description: "…",
  ready: true,
});
```

The shell renders whatever the manifests declare, filtered by `canAnywhere`. A new area never edits
the shell.

---

## 5. Building-block catalog

Import each from its own file (no barrels inside `components/` or `data/`).

### 5.1 Patterns — `src/components/patterns/`

| Component                               | Use it for                                                                                                                                                                   | Key props                                                                                                                                              |
| --------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `PageHeader`                            | Every page's `h1`, description, header actions                                                                                                                               | `title`, `description?`, `actions?`                                                                                                                    |
| `EmptyState`                            | A list with no rows. Never claim "there are none" when the user may just not see them                                                                                        | `title`, `children?` (hint)                                                                                                                            |
| `ErrorState` _(client)_                 | Any failed load: `describe()` text, correlation id, retry                                                                                                                    | `error`, `onRetry?`, `reference?`                                                                                                                      |
| `NoPermission`                          | A page/action the user lacks rights for                                                                                                                                      | `what?` ("creating customers")                                                                                                                         |
| `LoadMoreFooter` _(client)_             | Under a cursor list                                                                                                                                                          | `noun`, `hasMore`, `isLoading` ← `isLoadingMore`, `error` ← `loadMoreError`, `lastPageSize`, `onLoadMore` ← `loadMore` (all from `useCursorList`)      |
| `SearchBox` _(client)_                  | `?q=` search that replaces the URL                                                                                                                                           | `label` (screen reader), `placeholder`, `initial?`, `param = "q"`                                                                                      |
| `OptionPicker` _(client)_               | Type-ahead choice from a long list (suppliers, products); stores the id, shows the label (ADR-035)                                                                           | `options: {id, label, keys?}[]`, `value` (id or ""), `onChange(id)`, `placeholder?`, `ref?`, FormField wiring                                          |
| `DateRangeFilter` _(client)_            | "From date / To date" pair for a list or ledger; the URL holds plain dates, the route converts them with `dateRangeToInstants` (organization day boundaries, `to` inclusive) | `from?`, `to?` (as parsed from the URL)                                                                                                                |
| `PartyFilter` _(client)_                | "Only this supplier / customer" for a page that lists documents to choose from; the URL holds `?supplierId=` / `?customerId=` (`idParam()`)                                  | `label`, `param`, `value?`, `options` (empty hides it)                                                                                                 |
| `SelectFilter` _(client)_               | A short fixed list as a filter (status, warehouse, payment, invoicing); `?param=`, "All" removes it                                                                          | `label`, `param`, `value?`, `options`, `allLabel?`, `required?`                                                                                        |
| `FilterBar`                             | The row that holds a page's filters                                                                                                                                          | `children`                                                                                                                                             |
| `DateFilter` _(client)_                 | One date as a filter (as-of)                                                                                                                                                 | `param`, `label`, `value?`                                                                                                                             |
| `StatementTable`                        | A customer or supplier statement with the backend's running balance                                                                                                          | rows, `currency`, `timeZone`                                                                                                                           |
| `HubGrid`                               | The cards of an area's hub page; says "no access" when the user may open none                                                                                                | `orgSlug`, `cards: {href,title,description,icon?}[]`, `what`                                                                                           |
| `AddressFields` / `ContactFields`       | The fields of an address / contact dialog, shared by customer and supplier forms                                                                                             | `form`, `owner` ("customer"/"supplier"), (`typeLabels`, `editing`)                                                                                     |
| `ProductUnitSelect` _(client, catalog)_ | Which unit a document line is in (base unit, or one of the product's conversions)                                                                                            | `organizationId`, `productId`, `baseUomId`, `units`, `value`, `onChange`                                                                               |
| `StatusBadge`                           | Any enum shown as a badge                                                                                                                                                    | spread a meta: `{...META[value]}` → `label`, `tone`                                                                                                    |
| `MoneyText`                             | Every amount                                                                                                                                                                 | `amount` (decimal string), `currency` (org base currency or null)                                                                                      |
| `DateTimeText`                          | Every instant                                                                                                                                                                | `instant` (ISO), `timeZone` (org timezone or null → shows UTC)                                                                                         |
| `DetailSection` / `DetailField`         | Read-only record pages                                                                                                                                                       | section `title`; field `label`, `value` (node; null → "—"), `mono?`                                                                                    |
| `FormField`                             | Every form control: label, required mark, hint, error, aria wiring                                                                                                           | `label`, `required?`, `description?`, `error?`, `className?`, `labelClassName?` (e.g. `md:sr-only` in table-like rows), `children: (field) => control` |
| `FormError`                             | Form-level failure + backend messages about unknown fields                                                                                                                   | `error`, `messages?` (from `useSubmitForm`)                                                                                                            |
| `FormActions`                           | Submit + cancel row                                                                                                                                                          | `submitLabel`, `pending`, `onCancel?` or `cancelHref?`, `align?`                                                                                       |
| `StaleBanner`                           | 412 — someone saved this record since it was opened                                                                                                                          | `what`, `actionLabel?`, `onAction`                                                                                                                     |
| `CodeInput` / `FixedCode`               | Codes: upper-casing input on create; read-only on edit                                                                                                                       | `CodeInput` = `Input` props; `FixedCode` `code`, `note?`                                                                                               |
| `CheckboxField`                         | A labelled checkbox with hint                                                                                                                                                | `label`, `hint?`, checkbox props                                                                                                                       |
| `FormDialog` _(client)_                 | Small master-data create/edit in a dialog                                                                                                                                    | `trigger`, `title`, `description?`, `children: (close) => form`                                                                                        |
| `ConfirmDialog` _(client)_              | Any irreversible or consequential command                                                                                                                                    | `trigger`, `title`, `confirmLabel` (a verb), `destructive?`, `onConfirm: () => Promise`, `children` (consequence)                                      |
| `LifecycleButton` _(client)_            | Archive (confirmed) / Activate, with ALREADY_* handled                                                                                                                       | `label`, `noun`, `archived`, `consequence`, `onArchive`, `onActivate`, `size?`                                                                         |

### 5.2 Data — `src/data/`

| Building block                                                                  | What it guarantees                                                                                                                                                                                                                                                     |
| ------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `serverApi` + `unwrap` (`data/api/server.ts`, server-only)                      | Spring direct, timeout, correlation id, caller address forwarded; failures become `ApiError`                                                                                                                                                                           |
| `api` + `unwrap` (`data/api/browser.ts`)                                        | Through `/api/backend` proxy with the session cookies; failures become `ApiError`                                                                                                                                                                                      |
| `attempt(load)` (`data/api/attempt.ts`)                                         | Expected failures as values: 404 → not-found page, 401 → login, else `{ok:false,error}` for `<ErrorState>`; bugs still throw                                                                                                                                           |
| `loadWorkspace(org)` (`data/session/workspace.ts`)                              | Session + resolved organization (+ list), once per request                                                                                                                                                                                                             |
| `prefetched` + `prefetchCursorList` (`data/query/hydrate.ts`, `cursor-list.ts`) | Page 1 on the server, hydrated into the same cache key the browser uses                                                                                                                                                                                                |
| `useCursorList(key, fetchPage)`                                                 | `rows`, `hasMore`, `loadMore`, `isLoadingFirstPage`, `isLoadingMore`, `error` (first page), `loadMoreError` (rows kept), `lastPageSize`; restarts on an invalid cursor                                                                                                 |
| `orgKey` / `globalKey` (`data/query/keys.ts`)                                   | Every cache key starts with its scope; an object's keys live in its `keys.ts`                                                                                                                                                                                          |
| `useApiMutation({call, invalidates, refresh?})`                                 | One Idempotency-Key per intent, never auto-retried, declared invalidation, optional `router.refresh()`                                                                                                                                                                 |
| `ifMatch(version)`                                                              | The `If-Match` header value for master-data `PUT`s                                                                                                                                                                                                                     |
| `useSubmitForm({form, submit, fields, errorFields, onSuccess})`                 | The one submit lifecycle: 412 → `stale`; mapped code → field + focus; `details[]` → fields; rest → `formError`                                                                                                                                                         |
| `data/forms/fields.ts`                                                          | `codeField()`, `requiredText(max, msg)`, `optionalText(max)`, `optionalEmail(max)`, `orNone(v)`, `EveryField<T>`                                                                                                                                                       |
| `allPages(fetchPage)` (`data/api/all-pages.ts`)                                 | Read a **bounded** reference list whole (suppliers, products for a picker). Past 25 pages it fails with `WEB.LIST_TOO_LONG` (an `ApiError`, shown by `attempt()` as "narrow the list") — never rely on it for a document history; ask the backend for a filter (F-005) |

### 5.3 Domain and lib

| Building block                                                                      | Use                                                                                              |
| ----------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| `can(session, Permission.X, scope)`, `canAnywhere` (`domain/access.ts`)             | Hide what would fail; branch grants do not cover warehouses                                      |
| `Permission` (`generated/permissions.ts`)                                           | Permission codes as constants — never a string literal                                           |
| `formatMoney`, `formatQuantity`, `formatDateTime`, `formatDate`                     | The only way to show numbers and dates                                                           |
| `parseDecimal`, `addDecimals`, `compareDecimals`, `lineTotal` (`domain/decimal.ts`) | Exact decimal maths (BigInt) for live totals — never a JS `number` for money                     |
| `toLocalInput` / `fromLocalInput` (`domain/datetime.ts`)                            | `<input type="datetime-local">` ⇄ instant in the organization's timezone                         |
| `startOfDayInstant` / `endOfDayInstant` / `isCalendarDate` (`domain/datetime.ts`)   | A calendar date -> the organization's day boundaries (a range's `from` / inclusive `to`)         |
| `idParam()`, `dateParam()`, `dateRangeToInstants()` (`lib/url/filter-fields.ts`)    | URL filters that cannot break a page: strict id/date shapes, then dates -> instants in the route |
| `sumDecimals`, `subtractDecimals`, `trimDecimal` (`domain/decimal.ts`)              | Exact totals and tidy display of decimals                                                        |
| `normalizeCode`, `CODE_PATTERN` (`domain/code.ts`)                                  | The backend's code rule                                                                          |
| `LIFECYCLE_STATUS` (`domain/lifecycle-status.ts`)                                   | Active/Archived badge meta                                                                       |
| `describe(error)` (`lib/errors/describe.ts`)                                        | User-facing title/body/recovery for any error                                                    |
| `orgPath(slug, path)` (`lib/url/org-path.ts`)                                       | Every in-app link (typed `Route`)                                                                |
| `parseSearchParams`, `toSearchString`, `useUpdateSearchParams` (`lib/url/`)         | URL state                                                                                        |
| `safeNext(next)`                                                                    | Any redirect target from user input                                                              |

---

## 6. Writing a new pattern — checklist

1. It has **two real uses** today (rule U2). Otherwise keep it in the feature folder.
2. File in `components/patterns/<kebab-name>.tsx` (`.client.tsx` if interactive, with the reason).
3. A doc comment: **what it is for, and when not to use it**.
4. Props follow §3; every non-obvious prop has a one-line doc comment with a real value.
5. All states it can be in are visible: pending (`aria-busy`, disabled), error, empty.
6. Keyboard and screen reader work without the caller doing anything.
7. A test beside it (`*.test.tsx`) for the behaviour a user sees (roles, labels, text) — rule Q2.
8. Every existing copy migrated in the same change; the old private helper deleted.
9. Listed in §5.1 here and in `folder-structure.md`'s patterns line.

## 7. Writing a feature component — checklist

- Starts from `pnpm new:object` (structure) — never by copying another object folder.
- Reads only mapped shapes from `mappers.ts`; never a backend field name in JSX.
- Enums through meta maps; decisions through pure functions in the object folder, unit-tested.
- Writes only through the object's `mutations.ts` hooks; reads through `loaders.ts`/`queries.ts`.
- Every async view has loading (route `loading.tsx` or skeleton), empty, error with retry, success
  and no-permission (rule E3).
- Server component unless it must not be; the client leaf is as small as possible.
- Works at 390 px wide with no horizontal page scroll (tables scroll inside their own border).

## 8. Anti-patterns (each one has happened somewhere, or nearly)

| Don't                                                                     | Do                                                                               |
| ------------------------------------------------------------------------- | -------------------------------------------------------------------------------- |
| `isEdit`, `isDialog`, `compact`, `showX` flags piling up on one component | Two small components sharing a hook, or composition                              |
| A label for an enum written inline in JSX                                 | The meta map                                                                     |
| `useEffect(() => setX(derive(y)), [y])`                                   | Compute during render; React Compiler memoises                                   |
| `form.watch()` in render                                                  | `useWatch({ control, name })`                                                    |
| `Date.now()` / `Math.random()` in render                                  | A module-level helper or an event handler                                        |
| Reading a ref during render                                               | A callback ref or an effect                                                      |
| `fetch()` in a component                                                  | The object's `queries.ts` through `api`                                          |
| Number maths on money (`Number(a) * Number(b)`)                           | `lineTotal`, `addDecimals`                                                       |
| Passing the whole backend view to a client component                      | A mapped row with only what it shows                                             |
| Catching an error and showing `error.message`                             | `describe(error)` / `<ErrorState>` / `<FormError>`                               |
| Copy-pasting a sibling feature folder                                     | `pnpm new:object`, then fill in                                                  |
| A `utils.ts` / `helpers.ts` / `common/`                                   | Put the function where its responsibility is (`domain/`, `lib/url/`, the object) |
| `// eslint-disable-next-line` with no reason                              | `-- <reason>` (lint enforces it), and prefer fixing the code                     |
| A barrel `index.ts` inside `components/` or `data/`                       | Import from the file                                                             |
