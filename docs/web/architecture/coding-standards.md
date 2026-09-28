# Coding standards

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). The enforceable list is `rules.md`; this file is the
"how we write it" detail behind rules J1–J4, B4–B7, C6 and H3–H5.

## TypeScript

- `strict: true` (exists). Add `noUncheckedIndexedAccess` (W-005) — `rows[0].name` on an empty list
  then fails to compile instead of crashing a screen.
- No `any`. Use `unknown` and narrow. No non-null `!` without a comment proving it.
- Backend types come from `generated/schema.d.ts` only: `type ProductView = components["schemas"]["ProductView"]`.
  Never re-declare a backend shape by hand (rule A2).
- Backend enums (order status…) are modelled as the generated string unions; UI meta per status uses
  an exhaustive `switch` with a `never` check, so a new backend status breaks the build instead of
  showing nothing (rule J2).
- **Generated types are exact about `null`** since core plan 18f/18g (OpenAPI 3.1, measured
  2026-09-28: 1 626 values, one exception — `AccountBalanceView.asOf`, see `api-inventory.md` G-1).
  Trust `string | null`; check nulls with `== null` / `??`.
- Dates on the wire are ISO strings; convert at the edge that displays them (`domain/datetime`).
- Money and quantities arrive as exact **decimal strings** (`"375.0000"`). Never convert them to a JS
  `number`; display with `domain/money`/`domain/quantity`, compute previews only with `domain/decimal`
  (BigInt fixed-point, ADR-018).

## React and Next.js

- Server Component by default; client leaves are `*.client.tsx` starting with
  `"use client"; // <reason>` (rules C1–C6; convention confirmed by ADR-010).
- `page.tsx`/`layout.tsx`: read params, call loaders in parallel, compose. Nothing else (rule B4).
- Hooks: only in client files; custom hooks start with `use` and live next to what they serve
  (`features/<x>/queries.ts`), not in a global `hooks/` folder.
- No `useEffect` to fetch data or to sync props into state. Data comes from loaders or TanStack.
- Keys in lists are backend ids, never array indexes.
- Components: one responsibility (rule H4). Split when a file mixes loading, layout and interaction
  for different things; do not split into pieces with no meaning.

## Naming

- Files: `kebab-case.tsx` (the shadcn and Next convention already in the repo). Client files
  `*.client.tsx`. Tests `*.test.ts(x)` next to the file.
- Components: PascalCase, in Oakebase's words — `SalesOrderStatusBadge`, `ProductForm`,
  `ConfirmOrderDialog` (rule J4). Not `StatusThing`, `Form2`.
- Query keys `<entity>Keys`; loaders `load<Thing>`; mutations `use<Verb><Thing>`; policies
  `can<Verb><Thing>`; mappers `to<Shape>`.
- Folders are named for what they hold (`url/`, `money/`), never `utils/`, `helpers/`, `common/`,
  `misc/` (rule B6). The one exception is shadcn's `lib/utils.ts` → renamed `lib/cn.ts` in W-002.

## Comments

Match the backend's habit: explain **why**, not what. A comment is required when:

- a `"use client"` directive exists (the reason),
- a lint rule is disabled (the reason, on the same line — rule J3),
- code depends on a backend behaviour that is not obvious (cite the backend file or error code),
- a non-null assertion is used.

## Files and size

- One exported component per file (small private sub-components allowed).
- If a file needs a scroll to understand its outline, split it by responsibility.
- Barrel files only for a feature's public entry points (`index.ts`, `server.ts`), nowhere else.

## Code review checklist (self-review before reporting a task)

1. Backend fit: every endpoint, field, status and permission exists (api-inventory.md).
2. Server/client: the procedure in `server-client-boundary.md` applied; client props minimal.
3. Writes: Idempotency-Key per intent where required; `If-Match` on master-data `PUT`; no auto-retry.
4. Organization scoping: every key and request carries the organization.
5. Errors: categories handled; `correlationId` shown on unexpected ones.
6. States: loading, empty, error, success, refreshing, no-permission.
7. Accessibility: labels, focus, keyboard, announcements.
8. Code you can delete: anything unused, speculative, or duplicated.
