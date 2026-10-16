# Plan G2 — adopt core plan 23 (branches hold stock and are the only sellers; transfers)

> **SUPERSEDED BY G3 (`G3-locations-and-scoped-access.md`), 2026-10-16.** Core plan 25 (locations and org units; board threads B-003 and B-007) replaced the plan-23 contract this plan adopts. Kept as history of the plan-23 adoption that was started and abandoned; do not continue it.

Status: **in progress, 2026-10-14.** Source: shared thread B-002 (breaking contract) answering the owner's O-001.
Owner's model: a **branch** is a shop — it holds its own stock and is the **only** place that sells. A
**warehouse** only stores. They are separate and unconnected; a **stock point** is "a branch or a warehouse".
Stock moves between any two stock points by a **transfer** (request → dispatch → receive).

## Goal

The web app matches the new API: a sale names a branch and nothing else; stock screens and stock documents use a
stock point; branch managers can work at their branch; stock is moved with transfer documents.

## Slices (each ends green: unit tests, then the e2e that covers it)

1. **Contract** — `pnpm gen:api`, `gen:permissions` (48 permissions); fix the 50 compile errors.
2. **Stock points** — `GET /stock-points` picker (`kind`, `q`); the Stock, Movements, Reservations screens filter by
   `stockPointId`; adjustments take a stock point; balances show kind.
3. **Sales** — order, quick sale and standing-order forms choose a **branch only**; pages show `stockPoint`; branch-scoped
   permission checks (`SALES.SELL/READ/RECEIVE/MANAGE` at the document's branch).
4. **Purchasing** — receipt and direct purchase choose a **stock point** (warehouse or branch); `branchId` optional on
   purchase order, direct purchase, supplier invoice and payment; receive-scope checks at the stock point.
5. **Transfers** — list, new (request / send), detail with dispatch, receive, reject, cancel; availability per stock
   point; permissions `TRANSFER_REQUEST/DISPATCH/RECEIVE`; replaces the old instant transfer form.
6. **Organization** — branch `allowNegativeStock`; warehouse address/phone/email; `RETAIL` no longer creatable; the system
   "In transit" warehouse hidden.
7. **Docs/e2e** — e2e helpers and specs for the new flows, HANDBOOK/tracker/ADR, threads B-002 → ANSWERED.

## Out of scope

Backend changes; the printable documents; anything not in B-002.

## Verify by hand

`make dev`; Sales → New order shows one "Branch" field, no warehouse; Inventory → Stock lists branches and warehouses;
Inventory → Transfers: request from a warehouse to a branch, dispatch, receive; sign in as a branch-only user and sell.
