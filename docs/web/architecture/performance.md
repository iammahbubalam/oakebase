# Performance

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). Performance comes from the architecture first (rule I1):
fewer requests, less client JavaScript, server rendering, streaming. Memoization last, and only
measured.

## Where we are (measured 2026-09-27, `pnpm build` of `1a161c5` + regenerated types)

| Page | Client JS (gzip) | Note |
|---|---|---|
| `/` | 218 KiB, 12 chunks | the home page is a Client Component that fetches after load |
| `/login` | 312 KiB, 11 chunks | **110 KiB of it is zod 4** for a two-field form |

Method: sum of the gzip sizes of the `/_next/static/chunks/*.js` files each prerendered HTML
references. W-077 turns this into a repeatable script and a budget.

## Budget (proposed, to confirm when W-077 lands)

| Page type | Client JS budget (gzip) |
|---|---|
| Login | ≤ 150 KiB |
| List page | ≤ 250 KiB |
| Form / document page | ≤ 300 KiB |

A task that pushes a page over budget says so in its completion notes and in the PR — it is not
silently accepted.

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

| What | When | How |
|---|---|---|
| Client JS per page | every PR that adds a page or a dependency (CI, W-077) | build output + script |
| Server render time of list/detail pages | when a page feels slow | server log timings per loader |
| Core Web Vitals (LCP, INP, CLS) | before the first real users | browser devtools / Lighthouse on the reference feature |
