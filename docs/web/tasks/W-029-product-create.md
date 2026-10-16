# W-029 — Create product

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Feature modules

## Objective

A create form that validates for the user's convenience, submits exactly what the backend expects, and shows backend errors on the right fields.

## Context

First write in the app: proves W-013 and W-017.

## Scope

- route `…/catalog/products/new/page.tsx` (server) + `product-form.client.tsx`
- fields per `CreateProductRequest`; unit, category, tax code as selects from their lists
- client schema (`zod/mini`, ADR-019) mirrors the Bean Validation (name ≤ 200, code format, positive net weight, ISO country code)
- an `Idempotency-Key` per open form (accepted since core plan 19e) — a retried _Save_ replays the first result
- after success: invalidate `productKeys.all(orgId)`, go to the new product's detail

## Non-goals

- variants UI beyond choosing a parent
- attributes editor (free-form map) — shown read-only until a real need

## Depends on

W-013, W-017, W-028.

## Backend endpoints

- `POST /api/v1/products` → 201 `ProductView` — CATALOG.PRODUCT_MANAGE @ organization — `Idempotency-Key` optional
- `GET /api/v1/uoms?cursor&limit` → 200 `CursorPageUomView` — CATALOG.UOM_READ, super admin (global)
- `GET /api/v1/categories?organizationId*&cursor&limit` → 200 `CursorPageCategoryView` — CATALOG.CATEGORY_READ (filters) @ organization
- `GET /api/v1/tax-codes?cursor&limit` → 200 `CursorPageTaxCodeView` — CATALOG.TAX_CODE_READ, super admin (global)

## Business rules

Product `code` is unique per organization and **cannot be changed** after creation (`UpdateProductRequest` has no `code`); `barcode` unique per organization (`PRODUCT.BARCODE_TAKEN`); variants are one level deep (`PRODUCT.PARENT_HAS_PARENT`, `PRODUCT.ALREADY_HAS_VARIANTS`); a batch-tracked product needs `shelfLifeDays` (`PRODUCT.SHELF_LIFE_REQUIRED`); `baseUomId` must be an active unit (`PRODUCT.UOM_NOT_FOUND`). Products are archived/activated, never deleted (rule A7). Master-data creates accept an optional `Idempotency-Key` (core plan 19e) — send one per intent so a retry replays.

## Server / client

Page and select options loaded on the server; the form is a client leaf receiving only the option lists (id + label).

## Data flow

Door 3: `POST` through the proxy; no `If-Match` on create.

## States

editing · submitting (disabled) · field errors · form error · success redirect.

## Security

Organization id comes from the resolved route, not from a form field.

## Performance

Form JS within the 300 KiB budget.

## Accessibility

Required fields marked in text; errors announced; focus to first error.

## Files

- add `src/app/(app)/[org]/catalog/products/new/page.tsx`
- add `src/features/catalog/{schemas,mutations}.ts`, `components/product-form.client.tsx`

## Acceptance

- duplicate code → error under _Code_
- batch-tracked without shelf life → error under _Shelf life_
- success → detail page of the new product; list shows it

## Tests

Unit: schema. Component: backend field errors land on fields; submit disabled while pending.

## Manual check

_New product_ → leave _Name_ empty → client message. Fill it, use an existing code → "Another product in this organization already uses this code" under _Code_. Use a new code, tick _Batch tracked_ without shelf life → message under _Shelf life_. Fix → saved → detail page.

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `new/page.tsx` + `product-form.client.tsx` + `schemas.ts` (`zod/mini`, ADR-019, mirroring
the backend `Code` type and Bean Validation) + `mutations.ts` (`useCreateProduct`, Idempotency-Key per
open form). Unit, category and tax code selects come from the server (active ones). **Not done:
choosing a parent product** — it needs a searchable product picker (Combobox, design-system.md),
which does not exist yet; the form keeps an existing parent unchanged on edit. Checked live: empty
name/unit → client messages; existing code → "Another product in this organization already uses this
code." under _Code_, focused; batch tracked without shelf life → message under _Shelf life_; saved →
detail page, and the list shows it.
