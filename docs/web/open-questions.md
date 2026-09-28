# Open questions

A question found in the code goes here with: what I found · evidence · why it matters · options ·
recommendation · status. Design trade-offs are **decided** here and recorded as an ADR in
`decisions.md` (ADR-007); only money, legal/tax facts about the business, and irreversible actions
wait for the owner.

## Owner/design questions — all decided 2026-09-28

| Q | Topic | Decided in |
|---|---|---|
| Q-01 | How server data and client interactivity meet | ADR-008 — server pages + TanStack for interactive lists + writes through the proxy |
| Q-02 | Where the session is refreshed | ADR-009 — `proxy.ts`, one place |
| Q-03 | Folder structure, client-file naming | ADR-010 — as proposed, `*.client.tsx` |
| Q-04 | Lint mechanism for boundaries | ADR-011 — bundled `import/` rules, no new dependency |
| Q-05 | Where the organization lives | ADR-012 — URL segment by code |
| Q-06 | Roles and first screens | ADR-013 — permission-driven; business-day menu order |
| Q-07 | Phone-capable screens | ADR-014 — quick sale, stock on hand, delivery, goods receipt |
| Q-08 | First-run company details | ADR-015 — non-blocking banner |
| Q-09 | Home screen | ADR-016 — shortcuts + today's due deliveries |
| Q-10 | Client error reporting | ADR-017 — own server log |
| Q-11 | Money format, live totals | ADR-018 — lakh/crore grouping; BigInt fixed-point preview |
| Q-12 | zod in the browser | ADR-019 — `zod/mini` |
| Q-13 | Dates, business time entry | ADR-020 — `27 Sep 2026, 14:05`, org timezone, date + time |
| Q-14 | Bangla, dark mode | ADR-021 — deferred |
| Q-15 | Visual direction | ADR-022 — compact, neutral, system font |
| Q-16 | CI | ADR-023 — `web.yml` |
| Q-17 | Cache Components | ADR-024 — off |
| Q-18 | CSP | ADR-025 — nonces, report-only first |
| Q-19 | Deployment shape | ADR-026 — one instance, same host |
| Q-20 | Review agents | ADR-027 — architecture + security reviewers at W-027 |

## Backend gaps

**Closed 2026-09-27/28 by core plans 18 and 19:** Q-B01 (`/me` organization), Q-B02 (OpenAPI truth),
Q-B03 (idempotent master-data creates), Q-B04 (search), Q-B05 (stock on hand), Q-B06 (money as
strings), Q-B07 (names without N+1), Q-B08 (18d/18e lists), Q-B09 (refresh grace window). Details in
`docs/core/plans/18-frontend-readiness.md` and `19-frontend-contract-gaps.md`.

### Q-B10 — `AccountBalanceView.asOf` is null but not declared nullable
- **Found:** the 2026-09-28 truth check (68 `GET`s, 1 626 values) found one mismatch:
  `GET /api/v1/ledger/accounts/{id}/balance` without `asOf` returns `"asOf": null`, while the schema
  says `string` (required, not nullable).
- **Why it matters:** the generated type promises a string; code trusting it would crash. Tiny.
- **Smallest change:** mark the record component `@Nullable` (or always fill it with "now").
- **Until then:** the accounting mapper treats it as nullable (W-074).
- **Status:** OPEN — carry to the backend chat.

### Q-B11 — `/me.organization` lacks `timezone` and `baseCurrency`
- **Found:** W-011 (2026-09-28). `MeView.organization` is `{id, code, name}`. Staff without
  `ORGANIZATION.READ` (warehouse and branch roles, e.g. the demo storekeeper) cannot read
  `GET /organizations/{id}`, so the web app cannot learn their organization's timezone or currency.
- **Why it matters:** every date must be shown in the organization's timezone (ADR-020) and money
  in its base currency (W-020). Guessing `Asia/Dhaka` would be faking data (rule A9).
- **Smallest change:** add `timezone` and `baseCurrency` to `OrganizationRef` in `MeView` (both
  are already on the organization row; no new permission is needed to know where you work).
- **Until then:** `OrganizationContext.timezone`/`baseCurrency` are `null` for such users; W-020
  must decide the display when they are null (it is blocked on this for those users only).
- **Status:** OPEN — carry to the backend chat.
