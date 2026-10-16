# W-042 — Customer interaction timeline

## Status

REVIEW

## System

Feature modules

## Objective

Log and review visits, calls, emails and meetings with a customer.

## Context

The CRM seed; list is cursor-paged, newest first (core plan 18c).

## Scope

- timeline (cursor, newest first)
- log an interaction (type, business date/time, notes)
- edit, delete

## Non-goals

- reminders, tasks

## Depends on

W-040, W-020.

## Backend endpoints

- `GET /api/v1/customers/{customerId}/interactions?cursor&limit` → 200 `CursorPageCustomerInteractionView` — CUSTOMER.READ (filters) @ organization
- `POST /api/v1/customers/{customerId}/interactions` → 201 `CustomerInteractionView` — CUSTOMER.MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/customers/{customerId}/interactions/{interactionId}` → 200 `CustomerInteractionView` — CUSTOMER.MANAGE @ organization — `If-Match` **required**
- `DELETE /api/v1/customers/{customerId}/interactions/{interactionId}` → 204 `—` — CUSTOMER.MANAGE @ organization

## Business rules

Types VISIT/CALL/EMAIL/MEETING/OTHER; `occurredAt` is business time in the organization's timezone.

## Server / client

Pattern _List_ (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow

Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/features/customer/customers/components/interactions*`

## Acceptance

- new entry appears on top; load more for older ones

## Tests

Component: timeline states.

## Manual check

Customer page → _Log call_ "asked for price list" → appears on top with today's date in Dhaka time.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

- Mappers: `toCustomerInteractionRow` and `INTERACTION_TYPE_LABELS` mapped from API DTOs to view models; unit-tested in `mappers.test.ts`.
- Schemas: `customerInteractionSchema`, `CUSTOMER_INTERACTION_FORM_FIELDS`, and `toCustomerInteractionDefaults` with Zod validation, timezone conversion (org local datetime to ISO), and request builder; unit-tested in `schemas.test.ts`.
- Mutations: `useCreateCustomerInteraction` (with optional `Idempotency-Key`), `useUpdateCustomerInteraction` (`If-Match` optimistic locking), and `useDeleteCustomerInteraction` using mutation helpers and key invalidations.
- Loaders & Queries: `loadCustomerInteractions` added to server loaders (hydrated prefetch) and `customerInteractionsQuery` in queries for cursor-based pagination.
- Components:
  - Timeline component (`InteractionsTimeline`) implementing cursor-paged list, load-more footer, type badges, formatted datetime in organization timezone, and empty states.
  - Dialog form (`InteractionForm`) handling create and edit flows with timezone-aware datetime picker, interaction type selector, and backend field error mapping.
  - Action buttons (`LogInteractionButton`, `InteractionActions`) supporting edit dialogs and delete confirmations with `ConfirmDialog`.
- Integration: Integrated interactions timeline tab/section into customer detail page (`[id]/page.tsx` and `CustomerDetail`).
- Tests: Added comprehensive component tests in `interactions.test.tsx` verifying interaction creation with Idempotency-Key, editing with If-Match header, deletion, empty state, permission hiding, and cursor pagination / load more.
- Suite: `pnpm check` (321 tests passing) and `pnpm build` pass cleanly.
