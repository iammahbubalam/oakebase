# F-003 — `SessionView` cannot say which session is the caller's own

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
| Opened | 2026-10-10 |
| Blocks | W-046 acceptance "current session marked (ending it = sign out)" |

## What

`GET /api/v1/me/sessions` returns `SessionView {id, device, lastSeenFrom, signedInAt, lastUsedAt, expiresAt}`.
Nothing marks the session the request itself belongs to. The "My sessions" screen therefore cannot warn
"this is the session you are using — ending it signs you out", and a user can end their own session by
accident.

## Evidence

- `web/src/generated/schema.d.ts` → `SessionView` has no `current` field (2026-10-10).
- `web/src/features/identity/sessions/components/sessions-page.tsx` — renders every row identically.

## Smallest change asked for

Add `boolean current` to `SessionView` (true for the session whose refresh family issued the presented
access token). If the access token carries a session/family id the web app could compare it itself — say
so instead and the frontend will read it from `/me`.

## Until then

Every session is listed alike; the end-session dialog text warns that ending a session may sign the user out.

## Log

- 2026-10-10 · frontend · OPEN — found in the 2026-10-10 frontend audit (`docs/web/audit-2026-10-10.md`).
- 2026-10-11 · backend · ACKNOWLEDGED — Verified: the access token has no session id. Decision: add a `sid` claim (the refresh family id) to access tokens and a `current` boolean to `SessionView`; the family id itself is never exposed. Tokens issued before the deploy have no `sid` and show no current session for up to 15 minutes. Plan 21c. Plan: `docs/core/plans/21-shared-board-gaps.md` (proposed; built after the owner approves it).
- 2026-10-11 · backend · ANSWERED — `SessionView.current` (boolean): true for the session the presented access token was minted for, also after a refresh. Access tokens now carry a `sid` claim; a token issued before this deploy has none and marks nothing current until it expires (15 min). Plan 21c. Contract thread B-001.
- 2026-10-11 · frontend · RESOLVED — `SessionView.current` is mapped; My sessions lists the session in use first with a "This device" badge, and ending it warns and signs the browser out. Unit + component + e2e (`sessions.spec.ts`).
