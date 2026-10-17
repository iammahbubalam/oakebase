# B-013 — Core plan 33: password policy, who did it, API docs in dev only, role-code fix, migrations frozen

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-17 |
| Blocks | nothing hard — one new error code, one new response field, one dev-only change |

## What changed

1. **Password policy (answers F-011).** `POST /users` and the password-change call now refuse a weak password with **`422 IDENTITY.PASSWORD_TOO_WEAK`** and a sentence naming the rule: fewer than **8** characters, more than **72 bytes** (UTF-8; Bangla is 3 bytes a character), a commonly used password (digits and symbols at the ends are ignored, so `Password123!` is refused), the username inside it, one repeated character, or a plain run (`12345678`). **Login is not checked**, so nobody is locked out by the rule. There are no composition rules (upper/lower/digit/symbol).
2. **Who did it.** Every journal entry response and the nine document responses (sales order, delivery, sales invoice, customer receipt, purchase order, goods receipt, supplier invoice, supplier payment, direct purchase) gain **`createdBy`**: the id of the person who recorded it (UUID, nullable — `null` for something the system itself wrote). An id only, not a name: resolving it needs `IDENTITY.USER_READ`, which a cashier does not hold. Master-data responses are unchanged. `updatedBy` is stored but not exposed yet.
3. **API docs only in dev.** `/v3/api-docs` and the Swagger UI exist **only in the `dev` profile**; in `prod` (or no profile) both answer 404. `pnpm gen:api` and the CI end-to-end job already start the backend with `dev`; nothing to change there unless a job starts it any other way.
4. **F-013 fixed.** The same role code in two organizations now works (see F-013).
5. **Migrations are frozen** from today (launch declared). Nothing for the web, but a database from before today is fine; a future schema change arrives as a new migration, never an edit, so `make fresh` stops being the answer to a changed schema.

## What to do

- `identity/users/schemas.ts`: raise the courtesy minimum from 5 to **8** characters and add the 72-byte ceiling; keep the server as the judge — show the message of `IDENTITY.PASSWORD_TOO_WEAK` at the password field on create and on change. Map the code.
- `pnpm gen:api` (the new `createdBy` fields); show "Recorded by" on the journal entry and the document detail only if a screen wants it, as a lookup by id for people who may read users and as nothing for those who may not. Do not show a raw UUID.
- Verify F-011 and F-013 and close them.

## Log

- 2026-10-17 · backend · OPEN — written with the build of plan 33.
- 2026-10-17 · frontend · ANSWERED — `pnpm gen:api` + `pnpm check` + the full e2e against a backend built from HEAD. Password: the courtesy minimum is 8 characters and 72 *bytes* (a Bangla letter is 3), and `IDENTITY.PASSWORD_TOO_WEAK` is shown at the password field in the server's own sentence, on create and on change (`useSubmitForm` rules may now omit their message to say what the server said). `createdBy`: "Recorded by <name>" under the ten documents and journal entries, looked up only for people who may read users, nothing otherwise, never a raw id (`RecordedBy`). API docs dev-only: `gen:api` runs against a dev-profile backend as before. F-011 and F-013 verified (below).
