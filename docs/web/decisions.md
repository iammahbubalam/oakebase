# Decisions (ADRs)

Each: context · options · decision · reasoning · consequences · date. Append only; a decision is
changed by a new ADR that supersedes it, never by editing history. Open questions live in
`open-questions.md` until the owner answers; then they become an ADR here.

ADR-001 … ADR-005 were taken on 2026-09-26 before the design review and are carried over from the
old `PROGRESS.md` decision log. They are tool choices the owner made; they are **not** approval of
the scaffold's design (MASTER_PROMPT §0.1).

---

## ADR-001 — Next.js 16.3.6, App Router, TypeScript strict
- **Context:** a new web client for the Spring backend.
- **Options:** Next.js App Router · a Vite SPA · Remix.
- **Decision:** Next.js **16.3.6** (latest at the time), App Router, React 19, TypeScript `strict`.
- **Reasoning:** owner's choice; server rendering and a server-side BFF in one framework.
- **Consequences:** Next 16 is newer than most training data — read `web/node_modules/next/dist/docs/`
  before any Next.js decision (`web/AGENTS.md`). `middleware.ts` is now `proxy.ts`; `params`,
  `searchParams` and `cookies()` are async.
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-002 — Backend-for-frontend authentication with httpOnly cookies
- **Context:** the backend issues a 15-minute access token and a 30-day rotating refresh token
  bound to a device id; reuse of a refresh token revokes the whole session.
- **Options:** tokens in the browser (memory + `localStorage`) · Next.js holds the tokens.
- **Decision:** the browser talks only to the Next.js server; tokens live in httpOnly, SameSite=Lax,
  Secure (production) cookies; Next.js calls Spring with `Authorization: Bearer`.
- **Reasoning:** keeps a 30-day credential out of reach of any injected script; no CORS needed.
- **Consequences:** every browser call goes through Next.js (the `/api/backend` proxy); CSRF on our
  own routes is handled by SameSite + an Origin check; where refresh happens becomes a design
  question (Q-02).
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-003 — shadcn/ui on Base UI + Tailwind CSS 4
- **Context:** need accessible primitives without a heavy component library.
- **Options:** shadcn/ui · MUI · Mantine · hand-built.
- **Decision:** shadcn/ui (preset `base-nova`, primitives from `@base-ui/react`) + Tailwind 4.
- **Reasoning:** owner's choice; components are copied into the repo — owned code, not a dependency
  to fight.
- **Consequences:** primitives are reviewed like our own code; new ones are added with
  `pnpm dlx shadcn add` when a task needs them.
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-004 — pnpm via corepack
- **Decision:** pnpm (lockfile committed; `packageManager: pnpm@12.6.0`).
- **Reasoning:** owner's choice; strict dependency tree.
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-005 — Web documentation separate from core documentation
- **Decision:** `docs/web/` with its own PROGRESS, BACKLOG, decisions, questions and tasks.
- **Reasoning:** owner's choice; the two tracks move at different speeds, in separate chats.
- **Date:** 2026-09-26 · **Status:** ACCEPTED.

## ADR-006 — React Compiler on
- **Context:** the scaffold enabled `reactCompiler: true` with `babel-plugin-react-compiler` without
  review (`next.config.ts:5`).
- **Options:** keep · turn off and memoize by hand when measured.
- **Proposal:** keep. It is a stable, documented option in Next 16 (`reactCompiler.md`) that makes
  most hand-written `useMemo`/`useCallback` unnecessary (rule I2); cost is slightly slower builds.
- **Date:** 2026-09-27 · **Status:** ACCEPTED — owner approved 2026-09-28.

---

## ADR-007 — How open questions are settled from now on
- **Context:** on 2026-09-28 the owner told the backend chat to stop handing over yes/no lists and to
  decide trade-offs from the business and from how established systems solve them.
- **Decision:** the same applies to the web app. Design trade-offs are decided here, with the
  reasoning written down, then built in reviewable tasks. Only money, legal/tax facts about the
  business, and irreversible actions go back to the owner.
- **Consequences:** Q-01 … Q-20 are decided below (ADR-008 … ADR-027). Any of them can be reversed by
  a later ADR if the owner disagrees after seeing it built.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-008 — Data model: server-rendered pages, TanStack Query for interactive lists, writes through the proxy (Q-01)
- **Options:** (a) server loaders + TanStack prefetch/hydrate · (b) Server Actions + refresh · (c) props + client pages.
- **Decision:** (a), as the hybrid in `server-client-boundary.md`: read-only views are pure Server
  Components; interactive lists (load more, filters) are hydrated into TanStack Query; every write
  goes through `/api/backend` with the per-intent `Idempotency-Key` / `If-Match` headers.
- **Reasoning:** one owner per piece of data; cursor "load more" works without contortions; one
  typed path and one error model for every call. Server Actions would add a second write path whose
  gain (less JS for forms) is small in an ERP where every form is interactive, and whose action IDs
  break open tabs on each deploy. Odoo, SAP Fiori and most modern ERP front ends keep writes on an
  explicit API for the same reason.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-009 — One refresh point: `proxy.ts` (Q-02)
- **Decision:** `proxy.ts` refreshes an expiring access token for every page request, RSC request
  and `/api/backend` call, passing the new token to the render through request-header override and
  to the browser through `Set-Cookie`. The proxy route handler never refreshes.
- **Reasoning:** Server Components cannot set cookies; one refresh point means one single-flight map.
  The backend's 30 s retry grace (plan 19f.2) now covers the rare race across processes as a second
  safety net — the same layered design as Auth0/Okta rotation with a reuse interval.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-010 — Folder structure as proposed; client files are `*.client.tsx` (Q-03)
- **Decision:** `folder-structure.md` as written, including `data → lib → domain`; client
  components are named `*.client.tsx` and start with `"use client"; // <reason>`.
- **Reasoning:** the suffix shows the boundary in every import and file list, so a reviewer sees
  client code without opening files.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-011 — Boundaries enforced with the lint rules already installed (Q-04)
- **Decision:** `import/no-restricted-paths`, `import/no-cycle` (bundled in `eslint-config-next`)
  plus core `no-restricted-imports` / `no-restricted-syntax`. No new dependency.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-012 — The organization lives in the URL, by code (Q-05)
- **Decision:** signed-in routes are `/[org]/…` with the organization **code** in lower case
  (`/demo/sales/orders`); `/` redirects to the user's organization (`/me.organization`).
- **Reasoning:** the server always knows it; links are shareable; two tabs cannot interfere; cache
  keys separate naturally. Codes are immutable. Same pattern as Shopify admin (`/store/<handle>`) and
  GitHub (`/<org>/…`).
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-013 — Screens by role, menu order (Q-06)
- **Context:** the demo company models the real roles: owner/admin, branch manager, storekeeper,
  accountant, counter cashier.
- **Decision:** no per-role screens — everything is driven by permissions and scope. Menu order
  follows the business day: Sales, Purchasing, Inventory, Customers, Suppliers, Catalog,
  Accounting, Organization, Users. After sign-in everyone lands on Home (ADR-016); a user whose only
  capability is selling at one warehouse lands on Quick sale.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-014 — Phone-capable screens (Q-07)
- **Decision:** desktop-first. Built to work on a phone as well: **quick sale**, **stock on hand**,
  **record delivery**, **receive goods** — the counter, the van and the dock. Every other screen must
  not break on a phone (no horizontal page scroll) but is not optimised for it.
- **Reasoning:** Bangladeshi distribution runs on phones at the counter and in the field (plan 02 was
  written for "field staff work from phones"); back-office work stays at a desk.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-015 — First run: a banner, not a wizard (Q-08)
- **Decision:** while the organization still carries the seeded name "Main Organization", Home shows
  a non-blocking banner linking to the company-details form.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-016 — Home screen (Q-09)
- **Decision:** module shortcuts filtered by permission, plus **today's due deliveries**
  (`GET /recurring-order-templates/due`) for users with `SALES.READ` — real, actionable, and already
  computed by the backend. No invented metrics (reporting is deferred).
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-017 — Client error reporting to our own server log (Q-10)
- **Decision:** unexpected client errors are posted to a small Next.js route that writes one
  structured line to the server log (route, error category, correlation id, app version — no tokens,
  no personal data). No external service in V1.
- **Reasoning:** the data never leaves the business's machine; the backend already logs every
  server-side failure with the same correlation id, so support can join the two.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-018 — Money: Bangladeshi grouping, BigInt fixed-point for live totals (Q-11)
- **Decision:** money is shown with lakh/crore grouping and two decimals (`৳ 1,23,456.50`, via
  `Intl.NumberFormat("en-IN")` on the decimal **string**, never through a JS number); in tables the
  symbol goes in the column header ("Amount (৳)"). Forms show **live line totals** computed with a
  small in-house fixed-point helper on `BigInt` (`domain/decimal.ts`, scale 4 for money, 6 for
  quantity, round half-up) — a preview only; the backend's total is the one saved and shown after.
- **Reasoning:** lakh/crore grouping is what Bangladeshi businesses read (Tally, bank statements).
  The backend now sends exact decimal strings (plan 19f.1); `BigInt` is built into every browser, so
  exact arithmetic needs no new dependency.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-019 — `zod/mini` in client code (Q-12)
- **Decision:** client components import schemas from `zod/mini`; full `zod` only in server code.
- **Reasoning:** the full library is 110 KiB gzip of the login page; `zod/mini` is the same package's
  tree-shakable API, so no new dependency and the same validation semantics.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-020 — Dates and business time (Q-13)
- **Decision:** display `27 Sep 2026, 14:05` (day-month-year with a month name — never an ambiguous
  `09/10/2026`) in the **organization's timezone**. Business events are entered as **date + time,
  defaulting to now**.
- **Reasoning:** the backend orders two movements on the same afternoon by time
  (`CLAUDE.md` conventions); a month name removes the day/month confusion between British and US
  habits common in Bangladesh.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-021 — Bangla and dark mode stay deferred (Q-14)
- **Decision:** both stay in `BACKLOG.md`. Strings stay inside the component that owns them, so
  translation later is a sweep.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-022 — Visual direction: compact, neutral, system font (Q-15)
- **Decision:** compact density (32 px controls, 36 px table rows), neutral palette with one accent,
  **system font stack** (no web-font download; builds offline; Bangla fonts come from the OS later).
- **Reasoning:** ERP screens are scanned all day — density wins (SAP Fiori "compact", Odoo). No
  brand was given; neutral is easy to rebrand with one token.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-023 — CI for the web app (Q-16)
- **Decision:** `.github/workflows/web.yml` runs `pnpm check`, the API drift and inventory checks,
  the build, the JS budget and the dependency audit on changes under `web/` and on API changes.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-024 — Cache Components stay off (Q-17)
- **Decision:** `cacheComponents` off for V1. Every Oakebase page is per user and must be fresh.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-025 — Content Security Policy with nonces, report-only first (Q-18)
- **Decision:** nonce-based CSP set in `proxy.ts`; report-only for the first release, enforcing after.
- **Reasoning:** our pages are dynamic anyway (nonces require it); it is the Next.js-documented way
  and blocks injected scripts without `'unsafe-inline'`.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-026 — Deployment: one web instance, same host as the API (Q-19)
- **Decision:** V1 runs one Next.js instance behind the same reverse proxy as Spring, TLS at the
  proxy. More instances later are safe thanks to the backend's refresh grace window.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-027 — Frontend review agents (Q-20)
- **Decision:** create `web-architecture-reviewer` and `web-security-reviewer` when the first
  feature screen is built (W-027); accessibility is covered by the component tests and the owner's
  manual checks until a third agent earns its place.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — owner approved 2026-09-28.

## ADR-028 — A proxy 502/504 is a network failure (W-006, W-008)
- **Context:** when Spring does not answer, the browser still gets an answer — from our own proxy
  route. Treating that as a generic server fault would tell the user "something went wrong on our
  side" when the truth is "the server can't be reached, retry".
- **Decision:** the proxy answers `502 WEB.UNREACHABLE` / `504 WEB.TIMEOUT` (with a correlation id);
  `categorize()` maps 502 and 504 to `network`. Spring itself never returns either.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — decided while building W-008, reported to the owner.

## ADR-029 — Switching organization from a record page goes to its list (W-011)
- **Context:** a record belongs to one organization; "the same page in the other organization" for
  `/demo/catalog/products/<id>` is a guaranteed 404.
- **Decision:** the switcher keeps the path up to the first record id and drops the query string
  there (`/main/catalog/products`); list pages keep their filters. Odoo and NetSuite do the same:
  a company switch lands on the module, not on a foreign record.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — decided while building W-011, reported to the owner.

## ADR-030 — Only fetch failures become network errors; no `unstable_rethrow` (W-007)
- **Context:** Next.js signals dynamic rendering, `redirect()` and `notFound()` by throwing. A
  client that wraps every thrown error hides those signals (found by `pnpm build`: `/` failed to
  prerender). Next offers `unstable_rethrow`, but rule K3 keeps unstable APIs out without approval.
- **Decision:** the API clients wrap only what `fetch` itself throws on failure (`TypeError`,
  `DOMException`) and rethrow everything else unchanged. Tested with a Next-style signal.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — decided while building W-007, reported to the owner.

## ADR-031 — Expected backend failures are values, not thrown into `error.tsx` (W-019)
- **Context:** in production Next.js replaces a Server Component's error message with a generic one
  before it reaches `error.tsx`, so the boundary cannot tell "can't reach the server" from a bug. Next
  keeps a pre-set `digest`, but that is undocumented behaviour.
- **Decision:** loaders run through `attempt()` (`data/api/attempt.ts`): 404 → the not-found page,
  401 → /login, any other `ApiError` → a plain snapshot the page renders with `ErrorState` (category
  message, correlation id, the right recovery). `error.tsx` is left for bugs and shows the digest.
  This is the Next docs' own model: expected errors are return values, uncaught ones are exceptions.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — decided while building W-019, reported to the owner.

## ADR-032 — Native select, textarea and checkbox (W-017)
- **Context:** forms need Select, Textarea and Checkbox. shadcn would add Base UI widgets (portals,
  custom listbox) that re-implement what the browser already does.
- **Decision:** native `<select>`, `<textarea>`, `<input type="checkbox">`, styled like `Input`, in
  `components/ui`. Keyboard, screen readers and phones handle them with no JavaScript, and ERP option
  lists (units, categories, tax codes) are short. Long lists (products, customers) get a searchable
  Combobox when the first screen needs one (sales order lines).
- **Date:** 2026-09-28 · **Status:** ACCEPTED — decided while building W-017, reported to the owner.

## ADR-033 — Forward the caller's address to Spring (W-024)
- **Context:** the backend rate-limits sign-in **per client address** (20 a minute) and trusts
  `X-Forwarded-For` only from a local or private peer. Our Next.js server called Spring from its own
  address without forwarding the browser's, so every user shared one bucket — 20 sign-ins a minute
  for the whole company, and anyone could lock everyone out — and session and audit rows recorded
  the web server's address for everybody.
- **Decision:** every call our server makes to Spring on a user's behalf (sign-in, sign-out,
  refresh, the API proxy, Server Component reads) forwards the incoming `X-Forwarded-For` and
  `User-Agent` (`lib/session/client-address.ts`). Spring trusts it because our server is local. In
  production the reverse proxy in front of Next.js must **overwrite** `X-Forwarded-For` with the
  client address (not append a browser-sent value) — `security.md` → Deployment.
- **Verified:** 22 wrong sign-ins from one address → 429 with `Retry-After`; a sign-in from another
  address at the same moment → 200.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — found and fixed while building W-024, reported to the owner.

## ADR-034 — JavaScript budgets cap what each page adds (W-024)
- **Context:** the Phase 1 budgets (login ≤ 150 KiB) were set before measuring; React 19 + the
  Next.js 16 runtime alone are ≈ 157 KiB gzip on every page.
- **Decision:** budgets cap page-specific JavaScript on top of the code shared by all pages (login
  ≤ 40, simple ≤ 60, list ≤ 80, form ≤ 120 KiB gzip), with the resulting totals in `performance.md`.
  Levers already pulled: no schema library on the login page, toast host only when signed in,
  `"sideEffects": ["*.css"]` so area barrels tree-shake.
- **Date:** 2026-09-28 · **Status:** ACCEPTED — decided while building W-024, reported to the owner.

## ADR-035 — Type-ahead choice uses the platform `<datalist>` (D1)
- **Context:** product and supplier lists are too long for a `<select>`; the purchasing flow needs fast keyboard entry.
- **Decision:** `OptionPicker` (`components/patterns/option-picker.client.tsx`) wraps an `<input list>` +
  `<datalist>`; the form stores the option's id, the box shows its label; a code typed whole selects its
  option; unknown text clears the value. No combobox dependency.
- **Why:** zero dependencies and bundle, native on phones, announced by screen readers. **Revisit** if a list needs
  rich rows (several columns per suggestion) or more than a few thousand options.
- **Date:** 2026-10-10 · **Status:** ACCEPTED — decided while building plan D1, reported to the owner.

## ADR-036 — Document lines use the product's base unit only (D1, D3) — SUPERSEDED 2026-10-11: order, quick-sale, PO and direct-purchase forms now offer a unit picker (`ProductUnitSelect`, from the product's conversions; base unit is the default and is never sent as a non-base unit)
- **Context:** the purchase order and sales order forms need a unit for every line. The backend accepts any unit that has a conversion to the product's base unit (`PRODUCT.CONVERSION_NOT_DEFINED` otherwise), and conversions can be defined (W-032).
- **Decision:** the forms always use the product's **base unit** and show it next to the quantity. There is no unit picker yet, so "10 cases" is typed as the number of base units.
- **Why:** it kept the first purchase and sales flows small and correct (no conversion maths in the browser). It is a known gap, not a goal — W-054 and W-062 list "unit" in scope.
- **Revisit:** add a unit picker fed by the product's conversions, with the quantity and price converted by the **backend** (never in the browser, no float maths) — audit 2026-10-11 M-2.
- **Date:** 2026-10-11 · **Status:** ACCEPTED, FOLLOW-UP OPEN — recorded after the audit; it was an undocumented gap before.

## ADR-037 — The sales invoice form sends the unit price explicitly (D5)
- **Context:** the backend bills a delivery line at the order's exact quoted price when `unitPrice` is omitted, and at the given price when it is sent. The response carries no per-line total, so the UI recomputes the invoice total from quantity × price.
- **Decision (superseded 2026-10-12):** the form sent `unitPrice` for every billed line. With the unit picker (ADR-036 superseded) that billed 36 × 8.3333 = 299.9988 for 3 dozen at 100 (audit B-3).
- **Decision now:** the pre-filled price is shown per *base* unit for reference; a line whose price the user did not change is sent **without** `unitPrice`, so the backend bills the order's exact quote (300.0000). A price the user changed is sent, per base unit. The on-screen line total of an unchanged line is an estimate from the rounded price; the invoice page shows the exact posted amount.
- **Date:** 2026-10-11 · **Status:** SUPERSEDED by the decision above (2026-10-12).

## ADR-038 — Content-Security-Policy: nonce for scripts, inline styles allowed, every page dynamic (W-079)
- **Context:** output escaping is the first defence against injected script; Q-18 asks for a second layer.
- **Decision:** the proxy sets `Content-Security-Policy` on every page with a per-request nonce (`script-src 'self' 'nonce-…' 'strict-dynamic'`), `default-src 'self'`, `frame-ancestors 'none'`, `form-action 'self'`, `object-src 'none'`, and no third-party origin. Enforcing by default; `CSP_MODE=report-only` for a rollout. Styles may be inline: the toast and popup libraries inject `<style>`/`style=""` at runtime and cannot carry our nonce; inline style cannot run script. The root layout is `force-dynamic` because a prerendered page has no nonce.
- **Why:** an injected inline handler or script does not run (proved by an e2e); the e2e suite fails on any violation, so a screen that starts loading something new is caught the day it is written.
- **Revisit:** a nonce on the libraries' styles if they gain a nonce option (then drop `'unsafe-inline'`).
- **Date:** 2026-10-11 · **Status:** ACCEPTED — decided while building plan F10, reported to the owner.


## ADR-039 — Access is decided on the scope chain, with a third answer: `unknown` (G3)

- **Context:** core plans 25–28 replaced branch and warehouse by locations (nestable) under an optional org-unit tree; a grant covers everything beneath its scope.
- **Decision:** one pure function, `access(session, permission, target) → yes | no | unknown`, walks location → parent places → effective org unit → parent units → organization.
  `unknown` (the tree could not be read or completed) is **offered**; the server answers and a refusal redraws the page once.
- **Why:** hiding on a guess hides things the person may do; offering on a guess costs one calm refusal. The backend stays the authority (rule P1).
- **Proof:** 24 unit cases incl. the guide's six, 8 mutation checks, and `e2e/access-parity.spec.ts` (client rule = server rule for eight people × five operations × every place).
- **Date:** 2026-10-16 · **Status:** ACCEPTED — plan G3, owner "go".

## ADR-040 — The structure is read per request, never cached across requests (G3, D8)

- **Context:** the chain needs the location and org-unit lists for anyone who holds a non-organization grant.
- **Decision:** `loadStructureViews` is a `React.cache` read of the two lists, shared by the access check and the Locations screens; super admins and organization-wide roles pay nothing; each list loads alone.
- **Why:** no cross-request cache means no staleness and no invalidation rule to get wrong ("revocation is immediate"). Cost: two small GETs per page, for scoped people only.
- **Revisit:** if measured latency matters, a short per-session memo — not before.
- **Date:** 2026-10-16 · **Status:** ACCEPTED.

## ADR-041 — Behaviour keys on capabilities and `usage`, never on a type code or a kind (G3, backend rule 20)

- **Decision:** whether a place can sell, receive or hold stock is read from its capabilities; the system in-transit place is recognised by `usage: TRANSIT`. A location type's name and an org unit's `kind` are the business's own words: displayed, never branched on.
- **Why:** a new kind of place is a row, not a release. **Proof:** the grep gate for the old vocabulary, and e2e where a warehouse with `SELL` switched on sells and a store with it off does not.
- **Date:** 2026-10-16 · **Status:** ACCEPTED.

## ADR-042 — A person sees only what they may use; what they may use but the place cannot do is shown disabled with the reason (G3, backend rule 18)

- **Decision:** `locationChoices` / `loadPlaceChoices` give every place picker the two keys; a page with no usable place shows `CapabilityNotice` ("No place is set up to sell yet. Switch selling on under Organization → Locations…") instead of a dead form; an organization that holds no capability at all for the person is a plain "no access".
- **Date:** 2026-10-16 · **Status:** ACCEPTED.

## ADR-043 — Pickers over growing tables are searched on the server (H-5)

- **Decision:** a picker or filter over customers, suppliers or products is a `SearchPicker` / `SearchFilter`: it asks the backend's `?q=` (code starts with, name contains) for up to 20 rows after a 250 ms pause. A form keeps the products it has met in a `ProductRegistry` (the base unit and batch flag a line needs after the search is gone); a page reads only the one row a URL or prefilled value names (`load…Option` / `loadProductPick`). Phone numbers still find a customer through the backend's exact `/customers/lookup`. `allPages` stays for short lists (units, categories, accounts, roles).
- **Why:** reading whole tables stopped the order and sale screens at 5 000 rows and shipped every row to every line. **Proof:** `features/no-whole-table-pickers.test.ts` (mutation-checked), unit tests for the picker, the three searches and every converted form (on fake backends in `test/fake-*.ts`), and `e2e/pickers.spec.ts` (60 customers, suppliers and products; found by name, code and phone).
- **Date:** 2026-10-17 · **Status:** ACCEPTED.

## ADR-044 — Maps: Leaflet + OpenStreetMap, loaded on demand; location allowed for this site only (B-010)

- **Decision:** a customer address's place is entered by typing, pasting a coordinates/Google-Maps link, the device's location, or a click on an OpenStreetMap map (Leaflet 1.9.4, a lazy chunk). "Open in Maps" is a keyless Google Maps link. The CSP lets `img-src` load `https://tile.openstreetmap.org`; `Permissions-Policy` allows `geolocation=(self)`.
- **Why:** free, no key or billing, nothing sent to Google by our server; the two policy changes are the smallest that make the feature work, and each has a test pinning exactly what is allowed. **Cost:** OSM's tile policy suits a few field users; at scale host tiles or use a provider's free tier. Production HTTPS is needed for the location button.
- **Date:** 2026-10-17 · **Status:** ACCEPTED.

## ADR-045 — A form's "now" is taken when Save is pressed (audit M-5)

- **Decision:** a date-and-time field that defaults to "now" is stamped at the press of Save (`useSubmitForm({ stampNow: { fields, timeZone } })`) unless the person changed it; a retry after a failure sends the same moment (same body, same `Idempotency-Key`); a form that stays open after saving starts its clock again. `features/forms-take-now-at-save.test.ts` fails if a form with a "now" default does not pass `stampNow`.
- **Why:** a counter screen opened at 09:00 recorded its 12:30 sale as 09:00 — a wrong business date in an append-only ledger. **Proof:** unit tests with a controlled clock (opened 09:00, saved 12:30 → 12:30; typed date kept; retry keeps the moment).
- **Date:** 2026-10-17 · **Status:** ACCEPTED.

## ADR-046 — Production shape: one machine, containers, Caddy for HTTPS, forward-only database, backups proven by restoring

- **Decision:** `deploy/` is the production kit — compose (db, backend `prod` profile, web standalone image, Caddy with automatic HTTPS), `backup.sh` (refuses an empty dump, keeps 14 days), `restore-check.sh` (loads the newest dump into a throwaway database and checks the books balance), `smoke.sh` (HTTPS and the promised headers), a runbook (`deploy/README.md`), and the go-live importer (`scripts/import`, idempotent, check-then-apply). CI (`deploy-checks.yml`) proves the compose file, the Caddyfile, the web image build and a real backup→restore on every change to them; the real-backend e2e now also runs on pushes to `main`.
- **Why:** the owner has one business and one machine; each part has a test, and a backup nobody restored is a hope. **Not decided for the owner:** the machine/domain/provider (the README states what is needed), off-machine copies of dumps, Bangla (V1 stays English; first post-V1 item).
- **Date:** 2026-10-17 · **Status:** ACCEPTED (deployment target pending the owner).

