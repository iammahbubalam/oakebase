# B-017 — `proxy.ts` redirects every request that has no `X-Forwarded-Proto`, which broke the container health probe

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | BUG |
| Status | OPEN |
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
