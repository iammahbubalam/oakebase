# O-001 — Must every document carry both a branch and a warehouse?

| | |
|---|---|
| From | frontend (raised by the owner) |
| To | backend / owner |
| Type | QUESTION |
| Status | OPEN |
| Opened | 2026-10-12 |
| Blocks | nothing — the forms ask for both because the backend requires both |

## What

The owner's model: a branch and a warehouse are separate things with no link between them. Today every sales order,
delivery, quick sale, purchase order, goods receipt and direct purchase is stored with **both** a `branch_id` and a
`warehouse_id` (both `NOT NULL`), so the forms ask the user to pick both. The owner expects documents to need only
what they are about: a sale or purchase *for a branch*, a stock movement *at a warehouse*.

## Evidence

- `V13__purchasing.sql`, `V14__sales.sql`: `branch_id uuid NOT NULL` and `warehouse_id uuid NOT NULL` on the order and
  delivery/receipt tables. No relation between `branch` and `warehouse` (warehouses hang off the organization).
- Stock transfers and adjustments already take only warehouses; manual journal entries take no branch (the web form was
  asking for one anyway — fixed 2026-10-12).

## Options (the owner decides; none is built)

1. **Keep both.** Branch = whose books and whose sales figures; warehouse = where the stock moves. The UI preselects when
   there is only one of each (already so).
2. **A warehouse has an optional default branch.** The form asks for the warehouse and fills the branch; the user can change it.
3. **Branch optional on documents.** A document then belongs to the company and to a warehouse only; branch reports lose it.
4. **Warehouse optional on non-stock documents** (invoices, payments already have none).

## Until then

Forms are unchanged. Nothing on the web side can drop a field the backend requires.

## Log

- 2026-10-12 · frontend · OPEN — raised from the owner's question; no change made.
