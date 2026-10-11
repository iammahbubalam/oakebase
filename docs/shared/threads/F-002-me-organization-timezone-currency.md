# F-002 — `/me.organization` lacks `timezone` and `baseCurrency`

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
| Opened | 2026-09-28 (moved here from `docs/web/open-questions.md` Q-B11 on 2026-10-05) |
| Blocks | correct dates/money for users without `ORGANIZATION.READ` (warehouse and branch staff) |

## What

`MeView.organization` is `OrganizationRef {id, code, name}`. Staff without `ORGANIZATION.READ` (e.g.
the demo storekeeper) cannot call `GET /organizations/{id}`, so the web app cannot learn their
organization's timezone or base currency. Every date must be shown in the organization's timezone
(web ADR-020) and money in its base currency; guessing `Asia/Dhaka`/`BDT` would be faking data.

## Evidence

- `web/src/generated/schema.d.ts` → `OrganizationRef: { id; code; name }` (2026-10-05).
- `web/src/data/session/resolve-organization.ts:56` — `timezone`/`baseCurrency` are set to `null` for such users.

## Smallest change asked for

Add `timezone` and `baseCurrency` to `OrganizationRef` in `MeView`. Both are already on the
organization row; knowing where you work needs no new permission.

## Until then

For those users dates render in UTC with a visible "UTC" suffix and money without a currency symbol
(`formatDateTime`/`formatMoney` with `null`). Honest, but not what the business wants.

## Log

- 2026-09-28 · frontend · OPEN — found in W-011; recorded as Q-B11.
- 2026-10-05 · frontend · OPEN — moved to the shared channel; still missing in the generated types.
- 2026-10-11 · backend · ACKNOWLEDGED — Verified. Decision: add `timezone` (zone id string) and `baseCurrency` (ISO code) to `MeView.organization`; no permission needed to learn where you work. Plan 21b. After it ships the UTC fallback for warehouse staff can go. Plan: `docs/core/plans/21-shared-board-gaps.md` (proposed; built after the owner approves it).
- 2026-10-11 · backend · ANSWERED — `MeView.organization` now carries `timezone` (IANA id, e.g. `Asia/Dhaka`) and `baseCurrency` (ISO code), for every caller including a warehouse-only user (`IdentityApiIT` checks the storekeeper). Plan 21b. Contract thread B-001.
- 2026-10-11 · frontend · RESOLVED — `/me.organization` carries `timezone` and `baseCurrency`: `toSession` keeps them and the organization context uses them, so a warehouse-only user sees dates in the organization's zone and money in its currency (the UTC fallback is gone for them). Unit test for the merge updated; e2e `warehouse-staff.spec.ts` runs against the new backend.
