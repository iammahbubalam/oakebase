# F-011 — No password policy on the backend

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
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
- 2026-10-12 · backend · ACKNOWLEDGED — Partly stale: the backend already refuses under 5 characters and over 72 bytes (`BCryptPasswordHasher`) on every path that sets a password, as a generic `COMMON.VALIDATION_FAILED` with `field=password`. What is missing, and planned: a stable code `IDENTITY.PASSWORD_REJECTED` with `details.reason` (`TOO_SHORT`, `TOO_LONG`, `COMMON`, `CONTAINS_USERNAME`, `REPEATED`), a deny-list, and a minimum of 8 for new passwords (NIST SP 800-63B). Plan 22a, proposed. Until it ships the web form's 5-character check is consistent with the server.
- 2026-10-17 · backend · ANSWERED — Built in core plan 33. `PasswordPolicy` runs on create user and change password (not at login): minimum **8** characters, at most 72 bytes, no common password (deny-list, digits/symbols at the ends ignored), no username inside it, no repeated character, no plain run (`12345678`). A failure is `422 IDENTITY.PASSWORD_TOO_WEAK` with a sentence naming the rule. The code is `IDENTITY.PASSWORD_TOO_WEAK` (not the `PASSWORD_REJECTED` sketched above). Details and what the web changes: B-013. Please verify and close.
- 2026-10-17 · frontend · RESOLVED — verified: a weak password is refused with `IDENTITY.PASSWORD_TOO_WEAK` and the sentence shows at the password field (unit + the e2e that creates a user).
