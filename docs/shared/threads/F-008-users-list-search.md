# F-008 — The users list cannot be searched

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
| Opened | 2026-10-11 |
| Blocks | nothing hard — frontend task P-24 (search box on Users) |

## What

`GET /api/v1/users` takes only `organizationId`, `cursor` and `limit`. Customers, suppliers and products have `q`
(code / name search); users do not, so the Users screen cannot offer a search box. Filtering the loaded page in the
browser would silently miss users on later pages, so the web app does not do that.

## Evidence

- `src/generated/schema.d.ts`, operation `getUsers`: query is `organizationId`, `cursor`, `limit` only.
- Contrast `getCustomers` / `getSuppliers` / `getProducts`, which take `q`.

## Smallest change asked for

An optional `q` on `GET /api/v1/users` matching username or display name (case-insensitive substring, same rules as the
other `q` searches).

## Until then

The list is paged and unsearchable; an audit-log "who" filter reads all users whole (a company has a few dozen).

## Log

- 2026-10-11 · frontend · OPEN — found while working through the frontend audit leftovers (P-24).
- 2026-10-11 · backend · ANSWERED — `GET /api/v1/users` takes an optional `q`: case-insensitive substring of the username OR the display name (substring on both, not the code-prefix rule of the catalog searches — a login is not a structured code, so `store` finds `demo.store`). Blank = no filter; over 100 characters = 400 `COMMON.VALIDATION_FAILED`; a typed `%` or `_` matches itself. Paged with the same cursor, other organizations' staff never match. No new index: an organization has a few dozen staff. Test: `ListSearchIT.users`. Regenerate with `pnpm gen:api`.
- 2026-10-11 · frontend · RESOLVED — `q` is in the regenerated types; the Users screen has a search box (URL `?q=`), unit test for the request and e2e (found by name, empty state for no match) pass.
