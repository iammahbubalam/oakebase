# Plan F — Complete the app (authorised in one go by the owner, 2026-10-11)

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Status: **BUILT F1–F10 (2026-10-11); F11 open** — the owner asked for everything still missing to be implemented, bugs fixed and tested without
stopping for approval after each slice ("follow the software company rule … implement all the rest"). Each slice below is
still built to the same standard: recipe from the HANDBOOK, exact decimals, organization time, permission + scope, error
and empty states, unit + component + e2e tests, mutation checks on the risky parts, docs updated. The rules that do not
bend: no commit unless the owner says so; no secrets; throwaway database only; servers stopped after checking.

Backend support was checked against `generated/openapi.json`: every endpoint below exists.

| Slice | What | Tasks | Backend |
|---|---|---|---|
| F1 | Filter controls on all document lists (status, party, warehouse, date range), bars that survive errors | W-053 W-060 W-061 W-070, P-19 | exists |
| F2 | Customer statement | W-069 | `GET /customers/{id}/statement` |
| F3 | Customer prices (set, history) | W-067 | `/customer-prices` |
| F4 | Quick sale at the counter | W-066 | `POST /sales-orders/quick-sale` |
| F5 | Recurring order templates; today's due deliveries on Home | W-068 W-025 | `/recurring-order-templates/**` |
| F6 | Reservations view | W-051 | `GET /inventory/reservations` |
| F7 | Accounting: chart of accounts, fiscal years and periods | W-071 W-072 | `/accounts`, `/fiscal-*` |
| F8 | Accounting: manual journal, document journal, trial balance, account balance | W-073 W-074 W-075 | `/journal-entries`, `/ledger/**` |
| F9 | Audit log (super admin) | W-076 | `GET /audit-log` |
| F10 | Quality: JS budget script, CSP, client error reporting, race tests, CI workflow, dependency audit, business-flow e2e, streaming review | W-077…W-085 | — |
| F11 | Remaining audit items: unit picker on orders (ADR-036), invoice price from the order (ADR-037, needs F-006), small polish (L-4…L-7), dead code (P-34), duplicated address forms (P-35), string literals (P-36), users search (P-24), e2e journeys for users / roles / suppliers / sessions | M-2 M-3 L-* P-* | partly F-005/F-006 |

Each slice's report is in `docs/web/PROGRESS.md` and `change-log.md`; the hand-check steps are in its task file.
