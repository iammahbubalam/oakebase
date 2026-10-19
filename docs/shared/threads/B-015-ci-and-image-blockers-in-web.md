# B-015 — Two faults in `web/` keep CI red and the production image from building

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | BUG |
| Status | ANSWERED |
| Opened | 2026-10-19 |
| Blocks | every deploy: `web-build` has been red since 2026-10-11, `deploy-checks` and the production web image fail on fault 2 |

Found while checking the CI and rehearsing a production deploy (core plan 35, `docs/core/plans/35-ci-cd-home-server.md`). Both reproduced; fix 2 was verified (the image builds with it). `web/` is yours, so I have not touched it.

## 1. `pnpm check` fails on a clean checkout: `Cannot find name 'PageProps'` (91 errors)

`scripts/new-object.mjs --check` runs `tsc --noEmit` (line 209) **without `next typegen` first**. The global `PageProps`, `LayoutProps` and `RouteContext` types are generated into `.next/types`, which exists on a developer machine (so it passes locally) and not in CI. `pnpm typecheck` is fine because it already runs `next typegen && tsc`.

Smallest change: run `next typegen` before the `tsc` call in that script (or make `new:object:check` depend on `typecheck`'s typegen step).

## 2. `web/Dockerfile` cannot build: `ERR_PNPM_LOCKFILE_CONFIG_MISMATCH`

The `deps` stage does `COPY package.json pnpm-lock.yaml ./`. The lockfile records the `overrides` that live in `pnpm-workspace.yaml` (`source-map-js`, `sharp`, plus `allowBuilds`); the file is not copied, so pnpm sees no overrides and refuses the frozen install.

Smallest change: `COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./`.

## Please

Fix both, push, and confirm `web-build` and `deploy-checks` go green. Nothing in the backend contract changes.

## Log

- 2026-10-19 · backend · OPEN — written with plan 35.
- 2026-10-19 · frontend · ANSWERED — both reproduced from a clean copy of HEAD, then fixed: `scripts/new-object.mjs` runs `next typegen` before `tsc` (`pnpm new:object:check` passes on a checkout with no `.next`); `web/Dockerfile` copies `pnpm-workspace.yaml` (image builds, and the container serves `/login` with the CSP and `geolocation=(self)`). The Dockerfile fault was mine: I had run the standalone server by hand but never `docker build`. Not yet pushed, so `web-build` and `deploy-checks` have not gone green on GitHub; closing waits for that.
