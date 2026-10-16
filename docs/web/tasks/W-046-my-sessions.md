# W-046 — My sessions

## Status

REVIEW

## System

Feature modules

## Objective

Let a user see and end their own live sessions (lost phone).

## Context

Needs no permission — it is the user's own account.

## Scope

- list of my sessions (device, last used)
- end one session
- current session marked (ending it = sign out)

## Non-goals

- other users' sessions (W-044)

## Depends on

W-023.

## Backend endpoints

- `GET /api/v1/me/sessions` → 200 `array of SessionView` — signed in
- `DELETE /api/v1/me/sessions/{id}` → 204 `—` — signed in

## Business rules

`IDENTITY.SESSION_NOT_FOUND` if already ended.

## Server / client

Pattern _Detail_ (`ui-ux-patterns.md` §2): server page; action buttons are client leaves.

## Data flow

Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Device ids shown truncated.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/app/(app)/[org]/account/sessions/page.tsx`

## Acceptance

- ending another browser's session signs that browser out

## Tests

Component.

## Manual check

Sign in from two browsers → in A, _My sessions_ shows two → end B's → reload B → `/login`.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

- Mappers: Implemented `toMySessionRow` and `truncateDeviceId` to safely display user agent devices; unit-tested in `mappers.test.ts`.
- Cache keys & mutations: `mySessionsKeys.all`, `useEndSession` mutation with cache invalidation and `refresh: true`.
- Server loader: `loadMySessions` retrieving session list from `/api/v1/me/sessions`.
- UI Components:
  - `<EndSessionButton>`: confirmation dialog (`ConfirmDialog`) for terminating a session.
  - `<SessionsPage>`: server-rendered list of active sessions with device names, IP addresses (`lastSeenFrom`), sign-in time, and last active timestamp.
- Topbar navigation: Linked user display name in `<Topbar>` directly to `/[org]/account/sessions`.
- App routes: Created `src/app/(app)/[org]/account/sessions/page.tsx`, `loading.tsx`, `error.tsx`.
- Verification: Component tests in `sessions.test.tsx`, `pnpm check` (417 tests passing across 68 files), and `pnpm build` passed with zero errors.
