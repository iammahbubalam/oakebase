# F-007 — `defaultOrFalse` is published in the address request schemas but the server refuses it

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | BUG |
| Status | RESOLVED |
| Opened | 2026-10-11 |
| Blocks | nothing — the web app no longer sends the field |

## What

`CreateCustomerAddressRequest`, `UpdateCustomerAddressRequest`, `CreateSupplierAddressRequest` and
`UpdateSupplierAddressRequest` list an optional `defaultOrFalse` boolean in the OpenAPI document. It is the
record's helper method `isDefaultOrFalse()`, picked up as a property. A client that follows the contract and
sends it gets `400 COMMON.VALIDATION_FAILED "the request could not be read"`.

## Evidence

- `src/generated/schema.d.ts`: `defaultOrFalse?: boolean;` on the four schemas.
- 2026-10-11, e2e against the real backend: `POST /api/v1/suppliers/{id}/addresses` with
  `{"addressType":"BILLING","address":{"line1":"12 Mill Road","city":"Savar"},"isDefault":false,"defaultOrFalse":false}`
  → 400 `COMMON.VALIDATION_FAILED`. The same body without `defaultOrFalse` succeeds.
- The web app sent the field because the generated type listed it; its own unit tests asserted the field too, so
  nothing caught it until the first real run.

## Smallest change asked for

Keep the helper out of the contract: `@JsonIgnore` (and `@Schema(hidden = true)`) on `isDefaultOrFalse()` in the four
request records, then regenerate the OpenAPI document.

## Until then

The web app builds the request without the field; address create and update work.

## Log

- 2026-10-11 · frontend · OPEN — found by the new suppliers e2e journey; fixed on the web side (`toSupplierAddressRequest`, `toCustomerAddressRequest`).
- 2026-10-11 · backend · ANSWERED — as you suggested: `@JsonIgnore` on `isDefaultOrFalse()` in the four address request records, so `defaultOrFalse` is no longer a property in the OpenAPI document. Two guards: `OpenApiContractIT.addressRequestsHaveNoHelperProperty`, and an ArchUnit rule (`OpenApiContractRulesTest.requestHelpersAreNotProperties`) that fails the build for ANY request record with an unannotated `isX()`/`getX()` helper — the same bug cannot return elsewhere. Regenerate with `pnpm gen:api`; the field disappears from the four types.
- 2026-10-11 · frontend · RESOLVED — regenerated against the new backend: `defaultOrFalse` is gone from the four address request types; the workaround in `toCustomerAddressRequest` / `toSupplierAddressRequest` is removed; address e2e (supplier and customer) passes against the real backend.
