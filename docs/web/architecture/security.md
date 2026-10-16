# Security

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). The backend is the security boundary; the web app must
not weaken it and must not leak what it holds.

## Threats and how each is handled

| Threat                                           | Handling                                                                                                                                                                           | Enforced by                                                             |
| ------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------- |
| Token theft by injected script (XSS)             | Tokens only in httpOnly cookies; the browser never sees them (ADR-002)                                                                                                             | `[review]` + `lib/session` is `server-only` `[build]`                   |
| XSS through data                                 | React escapes text; **no `dangerouslySetInnerHTML`**, no rendering backend strings as HTML (rule F6); CSP as a second layer (ADR-025)                                              | `[todo: lint]` `react/no-danger` in W-003                               |
| CSRF on our routes                               | `SameSite=Lax` cookies **and** an Origin == Host check on every non-GET route (`lib/session/origin.ts`); a cross-origin custom header also forces a CORS preflight we never answer | `[review]`; W-008 adds a test                                           |
| Open redirect after login                        | `safeNext()` allows only same-site paths                                                                                                                                           | `[test]` `safe-next.test.ts`                                            |
| Reaching Spring endpoints the browser should not | Proxy allows only `api/v1/…` and refuses `api/v1/auth/*` (auth has its own routes)                                                                                                 | W-008                                                                   |
| Token refresh used twice → session revoked       | One refresh point, single-flight (ADR-009)                                                                                                                                         | W-009 test                                                              |
| Data of one organization shown in another        | Organization in every cache key; cache cleared on switch; per-request server QueryClient                                                                                           | W-011, W-012                                                            |
| Authenticated data in a shared cache             | No server-side caching of Oakebase data; no CDN caching of HTML (every page is dynamic)                                                                                            | `state-and-cache.md`                                                    |
| Secrets in the browser bundle                    | Only `NEXT_PUBLIC_*` variables reach the client; we have none. `OAKEBASE_API_URL` is server-only (`lib/config/server-env.ts`)                                                      | `[review]`; env inlined only when prefixed (`environment-variables.md`) |
| Leaking whole backend objects to the page        | Loaders return minimal view shapes; client props are the minimum (rule C7)                                                                                                         | `[review]`                                                              |
| IDOR through our proxy                           | The proxy forwards the user's own token; Spring checks permission **and** scope on every call; out-of-scope is 404                                                                 | backend                                                                 |
| Clickjacking                                     | `X-Frame-Options: DENY` / CSP `frame-ancestors 'none'`                                                                                                                             | W-005 / W-079                                                           |
| Logging secrets                                  | Logs carry route, status, correlationId, error category — never tokens, passwords, or personal data (rule F11)                                                                     | `[review]`                                                              |
| Vulnerable dependencies                          | `pnpm audit` in CI (rule K2)                                                                                                                                                       | W-083                                                                   |

## Headers (W-005 baseline, W-079 CSP)

Set in `next.config.ts` `headers()` for every route: `X-Content-Type-Options: nosniff`,
`Referrer-Policy: strict-origin-when-cross-origin`, `X-Frame-Options: DENY`,
`Permissions-Policy` (camera, microphone, geolocation off), `poweredByHeader: false`.
`Strict-Transport-Security` is set by the TLS-terminating reverse proxy in production (spec §15).

**CSP (ADR-025):** every Oakebase page is rendered per request anyway, so the Next.js **nonce** approach
(`content-security-policy.md`, which requires dynamic rendering) costs us nothing extra. Decided:
nonce-based CSP added through `proxy.ts`, report-only for the first release (ADR-025).

## Environment variables

| Variable                   | Where       | Secret?                                      |
| -------------------------- | ----------- | -------------------------------------------- |
| `OAKEBASE_API_URL`         | server only | no, but internal — never sent to the browser |
| (none with `NEXT_PUBLIC_`) | —           | —                                            |

`.env.local` is git-ignored (`web/.gitignore:34-35`); `.env.example` documents the variable.

## Things deliberately not done

- No client-side encryption, no "hiding" data with CSS — anything sent to the browser is public.
- No authorization logic in the proxy or in `proxy.ts` beyond "is there a session".
- No second session store (Redis etc.) — the refresh token _is_ the session; the backend owns it.

## Deployment: the reverse proxy and the caller's address (ADR-033)

The web server forwards `X-Forwarded-For` to Spring so rate limits, sessions and audit rows are per
user. The reverse proxy in front of Next.js must therefore **set** the header to the real client
address, discarding any value the browser sent — e.g. nginx `proxy_set_header X-Forwarded-For
$remote_addr;` (not `$proxy_add_x_forwarded_for`). Next.js must not be reachable except through it.
