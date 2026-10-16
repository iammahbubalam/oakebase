# W-023 — App shell, server-first

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Application architecture

## Objective

Render the shell on the server: menu filtered by permission, organization name, user name — with only the active-link highlight, switcher and sign-out as client leaves.

## Context

Today sidebar and top bar are whole client components fed by a client provider.

## Scope

**Already done by W-010/W-011 (2026-09-28):** the shell layout is server-rendered under `[org]`, the menu is filtered on the server (`visibleMenu`), the client `WorkspaceProvider` is gone, the organization switcher exists. What remains: active-link and sign-out leaves, the small-screen menu (Sheet), menu-filtering component test.

- server `app-sidebar.tsx` filtered with `canAnywhere()`; client `active-link.client.tsx`
- server `top-bar.tsx`; client `organization-switcher.client.tsx` (W-011), `sign-out-button.client.tsx` (full reload)
- menu definition with generated permission constants and the backend module order
- small screens: sidebar in a sheet
- remove `lib/session/workspace.tsx`

## Non-goals

- home page content (W-025)

## Depends on

W-010, W-011, W-016.

## Backend endpoints

`GET /api/v1/me`, `GET /api/v1/organizations` (via W-010/W-011); `POST /api/auth/logout` (our route).

## Business rules

Menus use "held anywhere in this organization"; buttons use the exact scope.

## Server / client

Server shell, three client leaves.

## Data flow

Session + organization from the page's first awaits.

## States

no module permitted → a single "No modules available to your account" message.

## Security

Sign-out revokes server-side then full reload (no cached data survives).

## Performance

Shell ships only the three leaves' JS — record the signed-in shell's JS size.

## Accessibility

Landmarks (`nav`, `main`, `header`), `aria-current="page"`, skip-to-content link.

## Files

- add `src/components/shell/{sidebar.client,topbar.client,active-link.client,sign-out-button.client}.tsx` (the menu itself comes from `features/registry.ts`)
- change `app/(app)/[org]/layout.tsx`
- delete `src/lib/session/workspace.tsx`

## Acceptance

- View Source of any signed-in page contains the menu and the user's name
- a user without SALES.READ anywhere does not see _Sales_
- sign-out lands on `/login` and Back does not show data

## Tests

Component: menu filtering from a session fixture.

## Manual check

Sign in as admin → the menu is in View Source. Create a user with only `CATALOG.PRODUCT_READ` at the organization (Users screen or API) → sign in as them → only _Products_. _Sign out_ → `/login`; press Back → still `/login` (or redirected there).

## Risks

none

## Open questions

Q-06 → decided, ADR-013

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. Top bar is a Server Component (`topbar.tsx`) with two client leaves:
`sign-out-button.client.tsx` (revokes, then a full `location.replace("/login")` — Back cannot show data)
and `mobile-menu.client.tsx` (the same menu in a left panel below the `md` breakpoint, closes on
navigation). Skip-to-content link; `main#content`. "No modules are available to your account yet"
when the menu is empty. Only the most specific menu entry is marked current (fixes Products +
Catalog setup both lit). **Kept the sidebar one client component** rather than one client leaf per
link: marking the most specific entry needs the whole menu. Checked at 390 px and 1280 px wide.
