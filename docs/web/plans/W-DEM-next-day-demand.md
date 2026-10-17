# W-DEM — Next-day demand screen (B-009)

Status: **BUILT 2026-10-17** to the design the owner approved with the V1 release plan (`V1-release-plan.md` §4, "go").

**Goal.** One screen for the person who plans the day: for a chosen day (default tomorrow in the organization's own day), what is wanted by
place and product from each source, what is on the shelf, and what is short — and one button that turns every standing order due that day
into a draft order.

**Route and menu.** `/sales/demand` (Sales hub card "Next-day demand"); readable by anyone with `SALES.READ` somewhere; the server limits the
rows to the places the person may read (a counter at one shop sees only that shop). Preparing needs the right to sell somewhere.

**What it shows.** A summary line (products · places · products short · "as of" time), "By product — all places" (standing orders, drafted,
confirmed, needs stock, shortfall) and, per place, the same rows plus "On the shelf". A shortfall is a symbol and words ("Short 20 L"), never
colour alone, and is per place — it is never netted across places (a surplus elsewhere is a transfer). Quantities are base-unit decimal
strings; "short" is an exact decimal comparison, no `Number`.

**Prepare.** "Prepare N draft orders" (N = standing orders due that day with no draft yet, narrowed to the chosen place) opens a confirmation:
a draft reserves no stock and checks no credit. It sends the existing `POST /recurring-order-templates/due/drafts` in calls of at most 200.
One press is one intent: each call's `Idempotency-Key` is `<intent key>-<batch number>`, so a retried press replays what went through and
continues, and two calls never share a key with different contents. If a call fails, the earlier ones are redrawn on the page and the dialog
shows the failure. Afterwards the quantity has moved from "standing orders" to "drafted"; the need and the shortfall stay.

**Files.** `features/sales/demand/{schemas,mappers,commands,loaders,mutations}.ts`, `components/{demand-table,prepare-drafts.client}.tsx`,
route `app/(app)/[org]/sales/demand/page.tsx`, hub card in `app/(app)/[org]/sales/page.tsx`, `addDays` and `formatCalendarDate` in
`domain/datetime.ts`. It is hand-built (not `new:object`): the generator makes list objects, this is a read-only report over one endpoint.

**Tests.** Unit: exact shortfall (beyond a double's precision), grouping and counts, batching (0, 200, 201, 450), pending ids, `addDays`;
component: the tables name every shortfall in words, a non-short product shows a dash, Prepare asks first, sends 200 + 1, derives the keys
from one intent, stops at the first failed call. e2e (`e2e/demand.spec.ts`, real backend): a day with 30 L drafted and 90 L due against
100 L → "Short 20", Prepare moves 90 from standing orders to drafted with the need unchanged; an empty day; the default day; the hub link;
garbage in the address. Persona: a counter at one shop never sees another place.

**Found while building.** `useApiMutation` renews the idempotency key only after a re-render, so calling one mutation twice in a row would
have reused the key for two different bodies (a 409 on the real backend). The prepare mutation therefore derives one key per call.
