# UI / UX patterns

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). Four screen types cover almost every Oakebase screen.
Each follows the same states and the same rules for commands.

## Screen types

### 1. List (products, customers, orders)

```
PageHeader: title · short description · primary action ("New product") if can()
Filters (client leaf, values in the URL): only filters the backend supports
Table: server-rendered first page · "Load more" footer (client leaf)
Row: code/number (link to detail) · the few columns that identify the row · status badge
```

- No page numbers, no "page 3 of 12" — the backend has no total (rule D9).
- Only the filters the backend offers today (e.g. customers by `stage`, accounts by `status`,
  orders by `status`). No client-side filtering of a loaded page — it would lie about what exists.

### 2. Detail (a product, a customer)

Header with name, code, status badge and the allowed actions; sections below. Read-only by
default; **Edit** opens the form. Archived records show a clear "Archived" banner and only
"Activate".

### 3. Form (create / edit master data)

- Business fields in the backend's order; required fields marked; defaults only when the backend
  has them (e.g. organization fiscal month defaults to 7).
- Submit disabled while saving (rule E3); one Idempotency-Key per open form (where the backend
  accepts it).
- Backend field errors under their fields; a general error above the buttons with its code.
- On 412: keep the input, show "changed by someone else — Reload".
- Leaving with unsaved changes asks for confirmation.

### 4. Document with commands (sales order, purchase order, invoice)

```
Header: number · status badge · customer/supplier · warehouse · business date (occurredAt, org timezone)
Lines table (read-only once past DRAFT)
Totals (displayed from backend values, never computed in JS — rule H7)
Command bar: only the commands the backend offers for the current status AND the user may run
Related documents: deliveries, invoices, receipts, journal entries (when the backend lists them)
```

- Commands are buttons named after the business act: **Confirm**, **Approve**, **Deliver**,
  **Record invoice**, **Receive payment**, **Cancel**, **Close**, **Reverse** — never "Save status".
- Posted documents are never editable or deletable (rule A6). Correction = the backend's
  **Reverse** command where one exists (deliveries, goods receipts, journal entries); otherwise the
  screen says how the business corrects it (the backend's `ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT`
  message explains it).

## States every async view defines (rule G3)

| State                | Looks like                                                                                                  |
| -------------------- | ----------------------------------------------------------------------------------------------------------- |
| Loading (first time) | skeleton the size of the content (`loading.tsx` or `<Suspense>` fallback)                                   |
| Empty                | EmptyState with what "empty" means here and the primary action if allowed ("No products yet — New product") |
| Error                | ErrorState with the message for its category, the `correlationId` when unexpected, and **Try again**        |
| Success              | the content                                                                                                 |
| Refreshing           | the content stays, a small spinner/"Updating…" near the title (rule G4)                                     |
| No permission        | NoPermission: "You don't have access to this" — for a module the user cannot read at all                    |

## Confirmations

| Action                                                                                                                                                        | Confirmation                                                                                                                                                                              |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Archive / deactivate master data                                                                                                                              | light: a dialog naming the record; reversible by Activate                                                                                                                                 |
| **Irreversible business commands** — confirm order, approve PO, post journal entry, record payment/receipt, deliver, receive goods, close period, **reverse** | a dialog that states the consequence in plain words ("This reserves stock and checks the customer's credit limit"), names the document, and has a verb button ("Confirm order"), not "OK" |
| Delete of a child row (address, contact, conversion)                                                                                                          | a dialog naming what is deleted                                                                                                                                                           |

No "Are you sure?" on harmless actions (opening, filtering, saving a draft).

## Keyboard

- Tab order follows reading order; Enter submits the form; Escape closes a dialog.
- Tables: rows are links (Enter opens). Arrow-key grid navigation only where a screen needs fast
  entry (quick sale lines) — decided in that task.

## Responsive rules per device class

Desktop-first ERP; phone-capable screens are quick sale, stock on hand, record delivery and receive goods (ADR-014):

| Class   | Width       | Rule                                                                                            |
| ------- | ----------- | ----------------------------------------------------------------------------------------------- |
| Desktop | ≥ 1024 px   | full shell: sidebar + content                                                                   |
| Tablet  | 640–1023 px | sidebar collapses to a sheet; tables scroll horizontally inside their card, never the page      |
| Phone   | < 640 px    | only the ADR-014 screens are designed for it; others must not break (no horizontal page scroll) |

## Dates, money, quantities

- Business time (`occurredAt`) in the **organization's timezone** (from `OrganizationView.timezone`)
  with one formatter (rule H8); forms ask for business date **and time**, defaulting to now (ADR-020).
- Money shown from the backend value with one formatter (ADR-018: lakh/crore grouping, e.g.
  `৳ 1,23,456.00`); quantities with the unit code; right-aligned, tabular figures.

## Small master data: list + dialog (W-039)

For records with a handful of fields (categories, units, tax codes; later branches, warehouses):
one list page; **New** and **Edit** open `FormDialog`; **Archive/Activate** are row actions through
`LifecycleButton`. No separate create/edit pages — they would be heavier than the task. Records with
many fields or sections (products, customers, documents) keep list → detail → edit pages.

## Forms: one submit lifecycle (2026-10-04)

Every form is the same five parts, so a new form is its fields and nothing else:

| Part     | Where                                                                                                                                  | Owns                                                                                                                                           |
| -------- | -------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------- |
| Schema   | `features/<area>/<object>/schemas.ts` built from `data/forms/fields.ts` (`codeField`, `requiredText`, `optionalText`, `optionalEmail`) | client validation mirroring Bean Validation; `*_FORM_FIELDS`; `*_ERROR_FIELDS` (business codes → field, catalog wording)                       |
| Submit   | `useSubmitForm({ form, submit, fields, errorFields, onSuccess })` (`data/forms/use-submit-form.ts`)                                    | clear → save → route the failure: 412 → `stale`; known code → its field (focused); `details[].field` → fields; rest → `formError` + `messages` |
| Feedback | `<StaleBanner>`, `<FormError>`                                                                                                         | "someone else changed it" with the way to the latest; category message + reference                                                             |
| Fields   | `<FormField>`, `<CodeInput>` / `<FixedCode>`, `<CheckboxField>`                                                                        | label, hint, error, `aria-*` wiring; codes editable only on create                                                                             |
| End      | `<FormActions>`                                                                                                                        | Save (spinner, `aria-busy`, disabled while saving) + Cancel (button in dialogs, link on pages)                                                 |

The user's input survives every failure. Small inline forms (set price, add conversion) use the
same hook and keep their single inline button.
