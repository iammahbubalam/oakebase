# F-003 — `SessionView` cannot say which session is the caller's own

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | OPEN |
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
