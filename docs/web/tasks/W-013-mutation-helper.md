# W-013 — Mutation helper: Idempotency-Key per intent, If-Match, invalidation

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Data architecture

## Objective

Make the correct write the easy write: one helper that sends the right headers, never retries, maps errors, and invalidates exactly what it declares.

## Context

Rules E1–E6. The proxy used to invent a key per request (removed in W-008), which would turn a retry into a second document.

## Scope

- `useIntentKey()`: a UUID created when a form/dialog opens, stable until the intent completes or is abandoned
- `useApiMutation({ call, idempotent, ifMatch, invalidates })`: sets `Idempotency-Key` when the endpoint requires it (list from `api-inventory.md`), `If-Match: "<version>"` for master-data `PUT`, no retry, `ApiError` out, invalidates the declared keys, optional `router.refresh()`
- type helper that makes `invalidates` mandatory

## Non-goals

- optimistic updates (rule E4 — none on business data)

## Depends on

W-006, W-008, W-012.

## Backend endpoints

All writes; which ones require `Idempotency-Key` / `If-Match` is listed per endpoint in `api-inventory.md`.

## Business rules

Same key + different body → 409 `COMMON.IDEMPOTENCY_KEY_CONFLICT`; replay → stored response. Missing header → 428. Stale `If-Match` → 412.

## Server / client

Client hooks.

## Data flow

Door 3 in `data-flow.md`.

## States

pending → disabled submit; success; error by category.

## Security

Keys are random UUIDs; nothing sensitive in them.

## Performance

n/a.

## Accessibility

Pending state exposed for the button's `aria-busy`.

## Files

- add `src/data/query/{intent-key,mutation}.ts` (+ tests)

## Acceptance

- pressing Save twice after a network failure sends the **same** key
- closing and reopening the form produces a **new** key
- a 412 keeps the form data

## Tests

Component tests with a stubbed client: same key across retries; new key for a new intent; headers present; invalidation called with the declared keys.

## Manual check

Covered in W-062 (create sales order): DevTools → Network → throttle to Offline after pressing _Save_ → back Online → _Save_ again → both requests carry the same `Idempotency-Key`; only one order exists.

## Risks

Forgetting to mark an endpoint idempotent → 428 in development (loud, good).

## Open questions

Q-01 → decided, ADR-008

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `data/query/intent-key.ts` (`useIntentKey`: a key per mount, `renew()` after success)
and `mutation.ts` (`useApiMutation({ call, invalidates, refresh })` — `invalidates` is required,
never retried, renews the intent on success, leaves the form alone on error; `ifMatch(version)`).
**No hand-kept list of which endpoints need which header:** the generated types already require
`Idempotency-Key` on the 25 document writes and `If-Match` on the 17 master-data PUTs — proven with
a probe that fails to compile without them. Tests: same key after a network failure, new key after
success and on a new mount, exactly the declared keys invalidated, `router.refresh()` when asked,
a 412 surfaces as `stale` with the intent kept.
