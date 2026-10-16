# Performance

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). Performance comes from the architecture first (rule I1):
fewer requests, less client JavaScript, server rendering, streaming. Memoization last, and only
measured.

## Where we are (measured 2026-09-27, `pnpm build` of `1a161c5` + regenerated types)

| Page     | Client JS (gzip)   | Note                                                        |
| -------- | ------------------ | ----------------------------------------------------------- |
| `/`      | 218 KiB, 12 chunks | the home page is a Client Component that fetches after load |
| `/login` | 312 KiB, 11 chunks | **110 KiB of it is zod 4** for a two-field form             |

Method: sum of the gzip sizes of the `/_next/static/chunks/*.js` files each prerendered HTML
references. W-077 turns this into a repeatable script and a budget.

## Budget (ADR-034, measured 2026-09-28 on a production build)

Every page pays a fixed floor: React 19 + the Next.js 16 runtime ≈ **157 KiB gzip** (Turbopack
build), plus the shared UI primitives. That floor is not ours to shrink page by page, so the budget
caps **what each page adds on top of the code shared by all pages**, and the totals follow:

| Page type | Page-specific JS (gzip) | Total today | Budget total | <!-- superseded by the measured table below -->
|---|---|---|---|
| Login | ≤ 40 KiB | 215 KiB (29 own) | ≤ 230 KiB |
| Home / simple page | ≤ 60 KiB | 238 KiB (51 own) | ≤ 250 KiB |
| List page | ≤ 80 KiB | 254 KiB (67 own) — Products | ≤ 270 KiB |
| Form / document page | ≤ 120 KiB | 287 KiB (100 own) — New product | ≤ 310 KiB |

Measured by summing the gzipped `<script>` files a page loads (signed in for app pages); "own" is
what the page loads beyond the scripts shared by every page. W-077 turns this into a script in
`pnpm check`. A task that pushes a page over budget says so in its completion notes and in the PR —
it is not silently accepted.

What moved the numbers so far (W-024): zod removed from the login form (react-hook-form's own rules
suffice for two fields); the toast host moved from the root layout to the signed-in layout (the login
page shows no toasts); `"sideEffects": ["*.css"]` in `package.json`, so an area's `index.ts` barrel no
longer drags every client component it re-exports into every page that imports one of them — the
Products list went from 292 to 254 KiB.

## Levers, in order

1. **Server Components by default** — table rows, headers, documents ship no component code.
2. **Parallel loaders** — a page starts every independent request before awaiting any; only true
   dependencies wait (`data-flow.md` → Waterfalls).
3. **Streaming** — `loading.tsx` per module for first paint; `<Suspense>` around slower sections
   with skeletons of the right size (no layout shift).
4. **Small client leaves** — only the interactive part is client; heavy, rarely used client code
   (a date picker, a permission-matrix editor) is loaded with `next/dynamic` when opened (rule I3).
5. **Fewer requests** — `/me` once per request (`React.cache`); no per-row lookups (documents
   already carry the names — core plan 19b).
6. **Prefetch** — `<Link>` prefetches visible links automatically; keep that working by not making
   whole trees client-side (rule I5).
7. **React Compiler** — already on (`reactCompiler: true`); hand-written `useMemo`/`memo` only with a
   measured reason (rule I2).

## Large lists

- Cursor pages of 50 (backend default), "load more" to append. There is no total count.
- Virtualization only when a real list, measured, is slow to render — not by default.
- No pulling whole tables into the browser to filter/sort/aggregate (rule D11). If a screen needs
  that, it is a backend gap.

## Server-side cost

Every page is rendered per request with 1–4 backend calls. Spring is on the same host or network;
each call carries a timeout (W-007). A slow backend call shows up as a streamed skeleton, not a
blocked page.

## What to measure, and when

| What                                    | When                                                  | How                                                    |
| --------------------------------------- | ----------------------------------------------------- | ------------------------------------------------------ |
| Client JS per page                      | every PR that adds a page or a dependency (CI, W-077) | build output + script                                  |
| Server render time of list/detail pages | when a page feels slow                                | server log timings per loader                          |
| Core Web Vitals (LCP, INP, CLS)         | before the first real users                           | browser devtools / Lighthouse on the reference feature |

## Measured 2026-10-11 (Next 16.3.8, `pnpm budget`, W-077)

Total gzip client JavaScript per page, from the build output (82 pages). Budgets are per type and enforced by `pnpm budget`
(run in CI after the build):

| Type                        | Budget  | Measured (typical → heaviest)        |
| --------------------------- | ------- | ------------------------------------ |
| Login                       | 240 KiB | 202                                  |
| Home and the not-found page | 300     | 160                                  |
| Simple / detail / hub       | 280     | 249–271 (`/customers/[id]` heaviest) |
| List                        | 300     | 239–264                              |
| Form / document             | 320     | 249–265 (`/sales/quick-sale` 265)    |

Server-rendered pages answered in 30–60 ms TTFB on a production build against the real backend (W-078). A page that
crosses its budget fails the build gate: say why in the task notes, then raise the budget here deliberately or fix the page.
