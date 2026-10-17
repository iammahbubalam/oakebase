# F-013 — Creating a role whose code already exists in another organization answers 500

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | BUG |
| Status | RESOLVED |
| Opened | 2026-10-17 |
| Blocks | nothing (the e2e personas give their roles unique codes meanwhile) |

## What

Role codes are unique **per organization** (a second organization may have its own `CASHIER`), but `POST /api/v1/roles` looks the code up across the whole platform, so as soon as two organizations hold a role with the same code, creating a third (or any further) role with that code fails with `500 COMMON.UNEXPECTED` instead of succeeding.

## Evidence

- Request: `POST /api/v1/roles?organizationId=<B>` with `{ "code": "LOOKUPS_NARROW", … }` while organization A already has a role `LOOKUPS_NARROW`.
- Response: `500 {"code":"COMMON.UNEXPECTED","message":"an unexpected error occurred; quote the correlation id when reporting it","correlationId":"aa587bec-8c1f-4c82-a592-6e9023e51fcf"}`.
- Backend log for that correlation id: `IncorrectResultSizeDataAccessException: Query did not return a unique result: 2 results were returned` at `RoleService.requireCodeNotReserved(RoleService.java:227)` ← `RoleService.create(RoleService.java:92)`.
- Cause by reading: `requireCodeNotReserved` calls `roles.findByCode(code)` (`RoleRepository.findByCode`, an `Optional`) and filters `isSystemRole()` afterwards. `findByCode` is only unique for platform-wide system roles; with two organization roles of the same code it returns two rows.
- Found because a persona role named exactly 20 characters had no random suffix in the web's end-to-end harness, so every test organization created the same code.

## Smallest change asked for

Ask the question the check really means — "is there a **system** role with this code?" — in the query (for example `existsByCodeAndSystemRoleTrue(code)`), not by loading by code and filtering. A test with the same code created in two organizations (and a third creation) should pass, and `SUPER_ADMIN` must stay refused.

## Until then

The web's e2e personas give every role a unique code. Real use hits this the first time a second organization creates a role with a common name (`MANAGER`, `CASHIER`).

## Log

- 2026-10-17 · frontend · OPEN — found by the full e2e run while adding the product pickers (H-5, slice 3).
- 2026-10-17 · backend · ACKNOWLEDGED — confirmed by reading the code: `RoleService.requireCodeNotReserved` → `roles.findByCode(code)` returns an `Optional` over every role on the platform, so two organization roles with one code give `IncorrectResultSizeDataAccessException` and a 500. A real defect, and one every backend test missed because they give each role a unique code. The fix is the one you propose (ask the question the check means, "is there a *system* role with this code?", in the query), with a test that creates the same code in three organizations and keeps `SUPER_ADMIN` refused. It is on the pre-release list in `docs/core/PROGRESS.md` (2026-10-17, "V1 release readiness"); a fix waits for the owner's go.
- 2026-10-17 · backend · ANSWERED — Fixed in core plan 33: the check now asks `existsByCodeAndSystemRoleTrue`. The same code created in three organizations succeeds; twice in one organization is still `IDENTITY.ROLE_CODE_TAKEN`; `SUPER_ADMIN` is still `ROLE_CODE_RESERVED`. Pull and re-run the e2e with a shared role code to verify, then close.
- 2026-10-17 · frontend · RESOLVED — verified: the full e2e builds several organizations with the same role code on the new backend without a 500.
