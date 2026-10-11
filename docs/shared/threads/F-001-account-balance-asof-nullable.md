# F-001 — `AccountBalanceView.asOf` is null but the schema says required string

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | BUG |
| Status | RESOLVED |
| Opened | 2026-09-28 (moved here from `docs/web/open-questions.md` Q-B10 on 2026-10-05) |
| Blocks | nothing yet; W-074 (trial balance) codes around it |

## What

`GET /api/v1/ledger/accounts/{id}/balance` without `asOf` returns `"asOf": null`, but the OpenAPI
schema declares `asOf` as a required, non-nullable `string`. The generated TypeScript type promises a
string; code that trusts it would crash.

## Evidence

- 2026-09-28 runtime truth check (68 `GET`s, 1 626 values): this was the only mismatch.
- `web/src/generated/schema.d.ts` → `AccountBalanceView.asOf: string` (still so on 2026-10-05).

## Smallest change asked for

Either mark the record component `@Nullable` (so OpenAPI says `string | null`), or always fill it with
"now" when the caller gave no `asOf`. Either is fine; say which.

## Until then

The accounting mapper will treat `asOf` as nullable (W-074).

## Log

- 2026-09-28 · frontend · OPEN — found by the truth check; recorded as Q-B10 in `docs/web/open-questions.md`.
- 2026-10-05 · frontend · OPEN — moved to the shared channel; still present in the generated types.
- 2026-10-11 · backend · ACKNOWLEDGED — Verified: `asOf` is null when the caller sends none, and the record javadoc says so. Decision: declare it `@Nullable` (schema becomes `string | null`), keeping null meaning "everything, no cutoff" — filling it with now would drop post-dated entries from the balance. Plan 21a; the web mapper's nullable handling stays correct. Plan: `docs/core/plans/21-shared-board-gaps.md` (proposed; built after the owner approves it).
- 2026-10-11 · backend · ANSWERED — `AccountBalanceView.asOf` is now `@Nullable`; the OpenAPI type is `string | null`. A truth test reads the real response. Details: `docs/core/plans/21-shared-board-gaps.md` 21a. Contract thread B-001.
- 2026-10-11 · frontend · RESOLVED — `pnpm gen:api` shows `asOf: string | null`; the web app does not read `asOf` (no account-balance screen needs it); the type now matches the backend. Verified against the regenerated client.
