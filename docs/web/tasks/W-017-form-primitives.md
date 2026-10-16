# W-017 — Form primitives and field wiring (incl. backend field errors)

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Design system

## Objective

One `FormField` that wires label, input, description and error accessibly, plus the missing inputs, and maps backend `details[].field` onto fields.

## Context

Login wires errors by hand (`login-form.tsx:61-70`). Every form screen needs the same wiring.

## Scope

- `components/patterns/form-field.tsx`: label, control slot, description, error with `aria-describedby`/`aria-invalid`
- add shadcn Select, Textarea, Checkbox
- `applyBackendFieldErrors(form, apiError)`: maps `details[].field` (incl. `lines[0].quantity` paths) to react-hook-form `setError`
- form-level error area showing category message + code

## Non-goals

- a form generator (never — `design-system.md`)
- date input (with W-020)

## Depends on

W-006.

## Backend endpoints

n/a.

## Business rules

Backend validation is the authority; client validation is UX only (rule H5).

## Server / client

Client components (form state).

## Data flow

Mutation error → `applyBackendFieldErrors`.

## States

idle, submitting (disabled), field errors, form error.

## Security

Client validation never trusted for security.

## Performance

Keep schema code out of the bundle if Q-12 picks that.

## Accessibility

Labels linked; errors announced; first invalid field focused on submit.

## Files

- add `src/components/patterns/form-field.tsx`, `src/data/api/field-errors.ts` (+ tests)
- add `src/components/ui/{select,textarea,checkbox}.tsx`

## Acceptance

- a backend 400 with `details[{field:"code"}]` shows under the Code field
- screen reader announces the error (checked with the browser's accessibility tree)

## Tests

Unit: field-path mapping. Component: error lands on the right field and focus moves there.

## Manual check

Covered in W-029: create a product with an empty name (bypass client check via devtools or send a duplicate code) → the message appears under the field and focus jumps to it.

## Risks

none

## Open questions

Q-12 → decided, ADR-019

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `components/patterns/form-field.tsx` (label, control via render function, hint, error — linked
with `aria-describedby`/`aria-invalid`; "(required)" in text), `patterns/form-error.tsx` (form-level
area: `describe()` title, messages without a field, reference when it is our fault),
`data/api/field-errors.ts` (`applyBackendFieldErrors`: `lines[0].quantity` → `lines.0.quantity`, first
error per field, focuses the first, returns the rest). **Select, Textarea, Checkbox are native elements**
styled like `Input` (ADR-032) rather than shadcn/Base UI widgets. Business-rule errors without a field
(`PRODUCT.CODE_TAKEN`) are mapped per form to their field with the catalog's wording. Fields stay
enabled while saving (only the submit button is disabled) — disabling them stopped focus moving to
the field the backend rejected.
