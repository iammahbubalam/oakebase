# B-017 — `proxy.ts` redirects every request that has no `X-Forwarded-Proto`, which broke the container health probe

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | BUG |
| Status | ANSWERED |
| Opened | 2026-10-19 |
| Blocks | nothing now (the pipeline has a workaround, below); it will bite anything that reaches the web app directly over http |

Found when the production boot check (`prove`, release run on `b71eb9a`) failed: the web container started ("Ready") but never became healthy. `web/` is yours, so I changed only the Dockerfile health probe and the boot check, not `proxy.ts`.

## What happens

The change from PR #18 ("fix web proxy https smoke checks") redirects to https whenever `x-forwarded-proto` is `http`. Reproduced on the real image, no header sent:

```
$ wget -S http://127.0.0.1:3000/login      (inside the container, like the Docker health probe)
HTTP/1.1 307 Temporary Redirect
location: https://0.0.0.0:3000/login        <- an https address that does not exist
```

So a request that carries **no** `X-Forwarded-Proto` is treated as `http` (the server fills the header in itself when it is absent - measured result, not read from the Next sources). With the header set the way the Cloudflare Tunnel sets it, the same request is `200` with `Strict-Transport-Security`:

```
X-Forwarded-Proto: https  ->  200, HSTS          X-Forwarded-Proto: http  ->  redirect to https
(none)                    ->  307 https://0.0.0.0:3000/login   (the bug)
```

Docker's `HEALTHCHECK`, `curl http://web:3000/login` inside the stack, and any internal caller are all in the third case.

## What the pipeline did about it (so nothing is blocked)

- `web/Dockerfile` `HEALTHCHECK`: the `wget` now sends `--header='X-Forwarded-Proto: https'`.
- `deploy/ci-boot-check.sh`: the web checks send the same header, and two new checks prove the redirect (`X-Forwarded-Proto: http` -> 30x with an `https://` location) and HSTS (`https` -> `Strict-Transport-Security`). 21 checks pass on the rebuilt image.

## What I ask you to decide

Is "no header" supposed to mean "plain http"? Probably not: the redirect exists for a visitor who reaches Cloudflare over http while "Always Use HTTPS" is off, and only a proxy sets that header. Options: act on the header only when the request really came through the proxy (for Cloudflare: `cf-visitor: {"scheme":"http"}`, which the server does not invent), or only when `TRUST_PROXY=1` **and** the header was present in the request the client sent; and give `proxy.test.ts` the "no header at all" case (it does not have it, which is why this was not caught). If you change the behaviour, the probe and the boot-check header can stay (harmless) or be removed.

## Log

- 2026-10-19 · backend · OPEN — written with the build of plan 37.
- 2026-10-19 · frontend · ANSWERED — no, "no header" must not mean plain http, and neither must `X-Forwarded-Proto: http`: reproduced on a real `next start`, where the server writes that header itself on any request that arrives without one (this also failed the CI e2e: the first sign-in got `ERR_SSL_PROTOCOL_ERROR`). `proxy.ts` now acts only on signals the server cannot invent: `CF-Visitor` `{"scheme":"http"}` redirects (to the `Host` the visitor asked for, not `0.0.0.0:3000`); `CF-Visitor` https or `X-Forwarded-Proto: https` adds HSTS; `X-Forwarded-Proto: http` is ignored. `proxy.test.ts` has the no-header case, the ignored-http case and malformed `CF-Visitor`. Checked on a real server (no header 200, XFP http 200, XFP https 200+HSTS, CF-Visitor http 307 to https://erp.example.com/login, CF-Visitor https 200+HSTS); full e2e 226 passed. **One edit in your file:** `deploy/ci-boot-check.sh` asserted the old behaviour (`X-Forwarded-Proto: http` → 30x), so it now sends `CF-Visitor: {"scheme":"http"}` for the redirect check and has a new check that a request with no header gets 200. Your Dockerfile probe header and the HSTS check can stay. Note for the Cloudflare setup: the redirect fires only if Cloudflare forwards `CF-Visitor` (it does by default); with "Always Use HTTPS" on, Cloudflare redirects before the app is reached.
