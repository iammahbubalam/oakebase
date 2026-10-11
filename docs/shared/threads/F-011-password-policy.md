# F-011 — No password policy on the backend

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | OPEN |
| Opened | 2026-10-12 |
| Blocks | nothing hard — see "Until then" |

## What

The backend accepts any password; the web form enforces 5 characters only as a courtesy. Creating or changing a password through the API (or a changed web app) can set a one-character password.

## Evidence

- `identity/users/schemas.ts` (web) is the only minimum; no `@Size(min=…)` on the user/password requests.

## Smallest change asked for

A minimum length (and ideally a deny-list of the obvious ones) on `POST /users` and the password-change request, with a stable error code the web app can show on the field.

## Until then

The web form refuses under 5 characters; the production deployment relies on trusted staff creating accounts.

## Log

- 2026-10-12 · frontend · OPEN — found in the principal frontend review (`docs/web/audits/frontend-principal-review-2026-10-11.md`).
