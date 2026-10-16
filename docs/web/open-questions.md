# Open questions

A question found in the code goes here with: what I found · evidence · why it matters · options ·
recommendation · status. Design trade-offs are **decided** here and recorded as an ADR in
`decisions.md` (ADR-007); only money, legal/tax facts about the business, and irreversible actions
wait for the owner.

## Owner/design questions — all decided 2026-09-28

| Q    | Topic                                         | Decided in                                                                         |
| ---- | --------------------------------------------- | ---------------------------------------------------------------------------------- |
| Q-01 | How server data and client interactivity meet | ADR-008 — server pages + TanStack for interactive lists + writes through the proxy |
| Q-02 | Where the session is refreshed                | ADR-009 — `proxy.ts`, one place                                                    |
| Q-03 | Folder structure, client-file naming          | ADR-010 — as proposed, `*.client.tsx`                                              |
| Q-04 | Lint mechanism for boundaries                 | ADR-011 — bundled `import/` rules, no new dependency                               |
| Q-05 | Where the organization lives                  | ADR-012 — URL segment by code                                                      |
| Q-06 | Roles and first screens                       | ADR-013 — permission-driven; business-day menu order                               |
| Q-07 | Phone-capable screens                         | ADR-014 — quick sale, stock on hand, delivery, goods receipt                       |
| Q-08 | First-run company details                     | ADR-015 — non-blocking banner                                                      |
| Q-09 | Home screen                                   | ADR-016 — shortcuts + today's due deliveries                                       |
| Q-10 | Client error reporting                        | ADR-017 — own server log                                                           |
| Q-11 | Money format, live totals                     | ADR-018 — lakh/crore grouping; BigInt fixed-point preview                          |
| Q-12 | zod in the browser                            | ADR-019 — `zod/mini`                                                               |
| Q-13 | Dates, business time entry                    | ADR-020 — `27 Sep 2026, 14:05`, org timezone, date + time                          |
| Q-14 | Bangla, dark mode                             | ADR-021 — deferred                                                                 |
| Q-15 | Visual direction                              | ADR-022 — compact, neutral, system font                                            |
| Q-16 | CI                                            | ADR-023 — `web.yml`                                                                |
| Q-17 | Cache Components                              | ADR-024 — off                                                                      |
| Q-18 | CSP                                           | ADR-025 — nonces, report-only first                                                |
| Q-19 | Deployment shape                              | ADR-026 — one instance, same host                                                  |
| Q-20 | Review agents                                 | ADR-027 — architecture + security reviewers at W-027                               |

## Backend gaps

**Closed 2026-09-27/28 by core plans 18 and 19:** Q-B01 (`/me` organization), Q-B02 (OpenAPI truth),
Q-B03 (idempotent master-data creates), Q-B04 (search), Q-B05 (stock on hand), Q-B06 (money as
strings), Q-B07 (names without N+1), Q-B08 (18d/18e lists), Q-B09 (refresh grace window). Details in
`docs/core/plans/18-frontend-readiness.md` and `19-frontend-contract-gaps.md`.

**Since 2026-10-05 backend gaps live in the shared channel, `docs/shared/` (read `BOARD.md`),** so
the backend sessions see them too. Open there: Q-B10 → [F-001](../shared/threads/F-001-account-balance-asof-nullable.md)
(`AccountBalanceView.asOf` nullability), Q-B11 → [F-002](../shared/threads/F-002-me-organization-timezone-currency.md)
(`/me.organization` without timezone/currency). Do not add new backend gaps here.
