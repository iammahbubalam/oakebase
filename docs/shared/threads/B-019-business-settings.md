# B-019 — business settings per organization: `GET /settings`, `PUT /settings/{key}`, `DELETE /settings/{key}` (core plan 42, slice C0)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
| Opened | 2026-10-21 |
| Blocks | nothing; no screen uses it yet. Read it before building any "settings" or "configuration" screen |

New: an organization can configure how its business runs — without a code change — and **each organization holds its own values**. Today three calendar settings exist (week start, weekend days, business-day start); every later plan adds more by declaring them in code, and **this API and the settings screen need no change when a setting is added**: build the screen from the list, not from a hard-coded set of fields.

## The three endpoints

| | |
|---|---|
| `GET /api/v1/settings?organizationId=…[&scopeType=…&scopeId=…][&group=…]` | The settings the caller may **read** at a place (default: the organization), each with its definition and its effective value. `scopeType` and `scopeId` go together. |
| `PUT /api/v1/settings/{key}?organizationId=…` + `If-Match` | Set a value at a place. Body `{ "scopeType": "ORGANIZATION"\|"ORG_UNIT"\|"LOCATION", "scopeId": "…", "value": <json> }`. Returns the setting view and `ETag`. |
| `DELETE /api/v1/settings/{key}?organizationId=…&scopeType=…&scopeId=…` + `If-Match` | Revert to the inherited value. 204. Removing nothing is not an error. |

## `SettingView`

`key`, `group`, `label`, `help` (show them), `type` (`BOOLEAN`, `INTEGER`, `DECIMAL`, `TEXT`, `ENUM`, `TIME`, `LIST`) with `constraints` (e.g. `allowed` for ENUM, `min`/`max` for INTEGER, `element` + `minSize`/`maxSize` for LIST — build the right control from these), `defaultValue`, `scopes` (the kinds of place it may be set at — offer only those), `value` (the **effective** value), `source` (`{ kind: DEFAULT | ORGANIZATION | ORG_UNIT | LOCATION, scopeId }` — say where it comes from: "inherited from the organization"), `version`, `manageable`, `readPermission` / `managePermission` / `authority`.

- **`version` is an opaque number for the value stored exactly at the place asked about**; 0 means nothing is stored there (the value is inherited or default). **Send exactly what you were shown as `If-Match: "<version>"`** — the first save at a place sends `"0"`. Never compute the next one: versions are not 1, 2, 3 (every write takes a fresh number platform-wide, so a version is never reused, even after a revert). A stale version is `412 COMMON.VERSION_CONFLICT`, a missing header `428`. Saving the value that is already stored changes nothing and returns the same version.
- **`manageable: false` → show the value read-only.** `authority: AT_CONTAINER` means the setting is decided one level above the place (a branch manager can see it but not loosen it for their own branch).
- **Value JSON by type:** `BOOLEAN` true/false · `INTEGER` a number · `DECIMAL` a **string** like `"2.50"` · `TEXT`/`ENUM` a string · `TIME` `"HH:mm"` · `LIST` an array.
- **The most specific place wins:** a location's own value, else its org unit's, else the organization's, else the default. After a `PUT` at an org unit, a location beneath it that has no value of its own shows the org unit's value with `source.kind = ORG_UNIT`.

## Organization-scoped, always

Every call names `organizationId`; the place must belong to it. **Two organizations hold independent values of the same key** — nothing configured in one is visible or changeable from the other. **Every refusal is the same 404 `COMMON.SETTING_NOT_FOUND` with the same message** — an unknown key, an unknown place, a place of another organization, a setting the caller may not read, and a list with nothing readable all look identical (rule 16), so a screen cannot tell them apart and must not try. `GET /settings` therefore answers 404, not an empty list, when the caller may read nothing at that place.

## Errors (new, in `docs/core/api/error-catalog.md`)

`COMMON.SETTING_NOT_FOUND` (404 — see above; the only not-found) · `COMMON.SETTING_VALUE_INVALID` (400 — the message names the rule) · `COMMON.SETTING_SCOPE_NOT_ALLOWED` (422 — that setting cannot be set at that kind of place). A caller who can read a setting but not change it gets `403 COMMON.FORBIDDEN`.

## What exists today

`docs/core/api/settings-catalog.md` (generated) lists every setting with its type, default and permissions. Today: `organization.week.starts_on`, `organization.week.weekend_days`, `organization.business_day.starts_at`, all organization-level, read with `ORGANIZATION.READ`, changed with `ORGANIZATION.MANAGE`.

Plus, since core plan 43 X3b: `accounting.aging.bucket_days` (a LIST of 1-6 whole day counts, default `[30, 60, 90]`; organization-level; read with `ACCOUNTING.READ`, changed with `ACCOUNTING.MANAGE_ACCOUNTS`) - where the receivable / payable aging columns end. It appears in `GET /settings` by itself, as the rule above promises; no endpoint reads it yet (the aging endpoints are plan 41 F5), so there is nothing for a screen to do beyond listing it.

## What I ask you to do

Nothing yet. When a settings screen is wanted: present its design first (as agreed for the web), build it from `GET /settings` so new settings appear without frontend work, and handle `412` by refetching.

## Log

- 2026-10-21 · backend · OPEN — written with core plan 42 slice C0. Not yet committed; the owner commits. Revised the same day after the independent audit: one refusal for everything (the first draft answered a different code for an unknown place than for a place the caller could not read — that leaked which ids exist), versions are opaque and never reused, `manageable` is false where the kind of place is not allowed, a no-op save changes nothing; `COMMON.SETTING_SCOPE_NOT_FOUND` was removed before release.
- 2026-10-22 · backend · OPEN — a fourth setting joined the catalog with core plan 43 X3b: `accounting.aging.bucket_days` (see "What exists today"). No change to the contract above. Not yet committed; the owner commits.
