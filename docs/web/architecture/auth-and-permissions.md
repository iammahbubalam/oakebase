# Authentication and permissions

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). Decided already: tokens live only in httpOnly cookies
set by the Next.js server (ADR-002); refresh happens in `proxy.ts` (ADR-009); the organization
lives in the URL by code (ADR-012). Backend facts updated for core plans 18/19 (2026-09-28).

## What the backend gives us (verified)

|                 |                                                                                                                                                                                                                                                                                                                                                             |
| --------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Sign in         | `POST /api/v1/auth/login {username,password}` + `X-Device-Id` → `{accessToken, refreshToken, displayName, accountId}`. Rate-limited (429).                                                                                                                                                                                                                  |
| Access token    | RS256 JWT, **15 min** (`application.yaml` `access-ttl: PT15M`).                                                                                                                                                                                                                                                                                             |
| Refresh         | `POST /api/v1/auth/refresh {refreshToken}` + `X-Device-Id` → a **new** pair. The old token may be retried for **30 s** from the same device while its successor is unused (grace window, audited as `IDENTITY.REFRESH_RETRY_ACCEPTED`, core plan 19f.2); after that, **presenting it again revokes the whole session family** (`IDENTITY.INVALID_SESSION`). |
| Sign out        | `POST /api/v1/auth/logout {refreshToken}` revokes it.                                                                                                                                                                                                                                                                                                       |
| Who am I        | `GET /api/v1/me` → `{id, type, displayName, superAdmin, organization {id, code, name}, grants[{permission, scopeType, scopeId}], permissions[]}`. `permissions` is flat and **scope-blind by design** (`MeController` javadoc).                                                                                                                             |
| Scope hierarchy | A grant at an **organization** covers its branches and warehouses; a grant at a **branch** covers only that branch; a **warehouse** grant only that warehouse (`AuthorizationServiceImpl`, "Scopes that a grant at a higher level would satisfy").                                                                                                          |
| Out of scope    | 404, same code as "does not exist"; lists quietly return only what you may see.                                                                                                                                                                                                                                                                             |

## Cookies (kept from the scaffold)

| Cookie    | Holds                                          | Lifetime                          | Flags                                                  |
| --------- | ---------------------------------------------- | --------------------------------- | ------------------------------------------------------ |
| `oke_at`  | access JWT                                     | 14 min (a minute under the token) | httpOnly, SameSite=Lax, Secure in production, path `/` |
| `oke_rt`  | refresh token                                  | 30 days                           | same                                                   |
| `oke_dev` | device id (random UUID, sent as `X-Device-Id`) | 5 years                           | same                                                   |

No token is ever in `localStorage`, `sessionStorage`, JavaScript memory or a URL (rule F1).

## Session state machine

One place owns it (`lib/session` + `proxy.ts`); everything else sees only **signed in** or **signed
out**.

```
                 login ok
   SIGNED_OUT ───────────────► ACTIVE (access valid)
      ▲   ▲                       │ access expired or < 60 s left
      │   │                       ▼
      │   │ refresh failed    REFRESHING  (single-flight per refresh token)
      │   └───────────────────────┤
      │                           │ refresh ok → new cookies
      │ logout / 401 after refresh└──────────────► ACTIVE
      └──────────────────────────────────────────
```

- **Page request** (HTML or RSC navigation/prefetch): `proxy.ts` reads the cookies. No `oke_rt` →
  redirect to `/login?next=…`. Access missing or about to expire → refresh **before** the page
  renders, set the new cookies on the response **and** on the request the page will see.
- **Proxy-route request** (`/api/backend/…`): same check in `proxy.ts` (ADR-009), so the route handler
  never refreshes.
- **Refresh fails** (revoked, expired, reused): clear cookies; page requests redirect to `/login`;
  API requests return 401 and the client does a **full reload** to `/login?next=<path>` — a full
  reload, not a client navigation, so no cached data from the old session survives (Next docs,
  `preserving-ui-state.md` → "State and authentication").

### Where refresh happens — decided: `proxy.ts` (ADR-009)

Server Components **cannot set cookies** while rendering (`cookies.md`: "Setting cookies is not
supported during Server Component rendering"). Once pages load data on the server, an expired
access token must be refreshed somewhere that _can_ set cookies.

| Option                                      | How                                                                                                                                                                                                                                                                                               | Verdict                                                                                                                                                                                                                                                                    |
| ------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **1. `proxy.ts` (chosen)**                  | Proxy runs before every page, RSC navigation, prefetch and — if its matcher includes it — every `/api/backend` call. It checks the access token's `exp`, refreshes through `refreshOnce`, and passes the new token to the render via request-header override and to the browser via `Set-Cookie`. | One refresh point for everything. Proxy runs on the Node.js runtime by default (`proxy.md` → Runtime), so the in-process single-flight map works. Proxy "should not be used for slow data fetching" — a refresh is one fast call, at most once per 14 minutes per session. |
| 2. Redirect to a refresh route              | A loader that sees an expired token redirects to `/api/auth/refresh?next=…`, which sets cookies and redirects back.                                                                                                                                                                               | An extra round trip on every expiry; RSC prefetches get redirects; two tabs race.                                                                                                                                                                                          |
| 3. Leave it in the proxy route only (today) | Server Components never load data.                                                                                                                                                                                                                                                                | That is the SPA model we are moving away from.                                                                                                                                                                                                                             |

**Why one place matters:** the backend kills the whole session if a refresh token is reused after
its 30 s grace window.
Two different modules each doing their own single-flight (proxy.ts and the route handler are
separate bundles) can both send the same old token at the same moment. With one refresh point,
one in-memory map sees every concurrent request.

**Limit, stated plainly:** single-flight is per Next.js process. Running more than one web instance
is covered by the backend's refresh grace window. V1 runs one instance (ADR-026).

## Where the organization lives — decided: the URL, by code (ADR-012)

Almost every endpoint takes `organizationId`. The server must know it to load data.

| Option                                                                    | Pros                                                                                                                                                                                                                      | Cons                                                                                             |
| ------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| **URL segment, by organization code** — `/demo/catalog/products` (chosen) | The server always knows it; links are shareable; two tabs on two organizations cannot interfere; cache keys and the router cache are naturally separated; codes are immutable (`UpdateOrganizationRequest` has no `code`) | One extra path segment on every URL                                                              |
| Cookie (`oke_org`)                                                        | Server knows it; clean URLs                                                                                                                                                                                               | Last switch in any tab wins for all tabs; a stale tab silently works on a different organization |
| `localStorage` (today)                                                    | —                                                                                                                                                                                                                         | Server never knows it (forces client-side loading); same two-tab problem                         |

`/` redirects to `/<me.organization.code>` (lower case). With a single organization the URL is simply `/demo/…`.

## The user's organization

`/me` returns the account's own organization (`organization {id, code, name}`, core plan 19 — the
Phase 1 gap Q-B01 is closed), so a storekeeper whose grants are all at one warehouse still lands in
their organization. `GET /organizations` (filtered to organization-level `ORGANIZATION.READ`) is
only needed for the switcher of users who can see more than one.

## Permissions in the UI — `can(permission, scope)`

The frontend **never decides** authorization; it only hides what would fail (rule F3).

```ts
// domain/access.ts — pure, unit-tested, no React
can(session, "SALES.SELL", {
  type: "WAREHOUSE",
  id: w.id,
  organizationId: org.id,
});
```

Rules, mirroring the backend exactly:

1. `session.superAdmin` → true (the backend bypasses every check; `grants` is then empty and must
   not be read as "may do nothing" — `MeView` javadoc).
2. A grant for that permission at `ORGANIZATION = scope.organizationId` → true.
3. A grant at exactly the scope (`BRANCH` or `WAREHOUSE` with that id) → true.
4. Otherwise false. A branch grant does **not** cover warehouses (warehouses hang off the
   organization, not a branch).

- **Permission codes are generated constants** (`generated/permissions.ts` via `pnpm gen:permissions`, from
  `docs/core/api/permission-catalog.md`): `Permission.SALES_SELL`. A typo is a type error, not a
  silently hidden menu (rule F4). The area manifests' `permission` is typed with them (W-010).
- **Menu items** use "held anywhere in this organization" (e.g. show _Sales_ if the user may
  `SALES.READ` at the organization or at any of its branches/warehouses).
- **Buttons** use the exact scope of the record. Since core plan 19f.3, logistics documents (sales
  orders, deliveries, goods receipts, direct purchases) are readable with `READ` at the
  organization **or the document's warehouse**; purchase orders with `READ` at any warehouse of the
  organization; money documents (invoices, receipts, payments, statements, prices, templates) only
  at the organization. So "can confirm this order" = `(can(SALES_READ, org) ||
can(SALES_READ, order.warehouse)) && can(SALES_SELL, order.warehouse)`. Each feature's
  `policies.ts` encodes these pairs, verified against the service when the task starts.
- **Out-of-scope record by direct link** → the backend answers 404 → the page shows "Not found or
  not available to you" — never "forbidden", never a hint the record exists (rule F5).
- `can()` is computed on the server from `getSession()`. Client leaves receive either a boolean prop
  ("show the archive button") or a small snapshot of grants — never the raw `/me` body.

## Route protection

| Layer         | Does                                                                                     | Does not                                                                           |
| ------------- | ---------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------- |
| `proxy.ts`    | Optimistic check: no session cookie → `/login`. Refresh.                                 | Authorization. Data reads. (Next docs: "should not be your only line of defense".) |
| Page / loader | Reads the session (`getSession()`, cached per request), passes scope-aware booleans down | Trust the layout's check — layouts don't re-render on navigation                   |
| Backend       | Enforces permission **and** scope on every call                                          | —                                                                                  |

## Sign-in and sign-out flows

- **Sign in:** `/login` form → `POST /api/auth/login` (same-origin only) → cookies set → full
  navigation to `safeNext(next)` (open-redirect guarded, tested).
- **Sign out:** `POST /api/auth/logout` → backend revokes the refresh token → cookies cleared →
  `window.location.assign("/login")` (full reload clears the query cache and every component's
  state).
- **Expired mid-session:** 401 from the proxy route after a failed refresh → the one session handler
  (in `data/api`'s browser client) does the full reload to `/login?next=<path>`. Unsaved form input
  is lost — acceptable for V1; a "draft kept" behaviour would be a later task if the owner wants it.
