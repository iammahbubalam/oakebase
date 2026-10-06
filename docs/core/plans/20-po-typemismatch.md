# PO Typemismatch Resolution Plan

Goal: Resolve type errors in PO feature modules to pass CI gates.

## In Scope
- Mappers: Correctly map response fields to `PurchaseOrderRow`/`PurchaseOrderDetail` (Fix `poNo`, `occurredAt`).
- Mutations: Fix `Idempotency-Key` or Query parameter pass-through (using correct API types).
- Schemas: Remove invalid Zod methods (`min` on `array`).
- Component types: Ensure `PurchaseOrderDetail` properties (`code` → `poNo`) used in UI match the mapper.

## Open questions
- Ensure total amount calculation in mapper matches backend schema fields.

## Acceptance
- `pnpm --dir web check` passes.
- `pnpm --dir web build` passes.
