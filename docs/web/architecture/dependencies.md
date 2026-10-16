# Dependencies

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). What `web/package.json` contains, why, and what to do
with each. Versions from `web/package.json` at `1a161c5`.

## Runtime dependencies

| Package                                  | Version         | Why we have it                                                                      | Verdict                                                                                          |
| ---------------------------------------- | --------------- | ----------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| `next`                                   | 16.3.6          | framework (ADR-001)                                                                 | keep                                                                                             |
| `react`, `react-dom`                     | 19.2.8          | framework                                                                           | keep                                                                                             |
| `@base-ui/react`                         | ^1.8.0          | accessible unstyled primitives under shadcn (ADR-003)                               | keep                                                                                             |
| `class-variance-authority`, `cn`         | ^0.7.1, ^0.4.0  | shadcn variant and class helpers; `cn` is published by shadcn (verified 2026-09-26) | keep                                                                                             |
| `lucide-react`                           | ^1.48.0         | icons (shadcn default)                                                              | keep                                                                                             |
| `sonner`                                 | ^2.0.8          | toasts (shadcn's toast)                                                             | keep                                                                                             |
| `tw-animate-css`                         | ^1.4.0          | shadcn animations (CSS only)                                                        | keep                                                                                             |
| `@tanstack/react-query`                  | ^5.103.2        | client server-state cache                                                           | keep (ADR-008)                                                                                   |
| `openapi-fetch`                          | ^0.17.0         | typed fetch over the generated `paths`                                              | keep                                                                                             |
| `react-hook-form`, `@hookform/resolvers` | ^7.88.0, ^5.9.1 | form state, field errors                                                            | keep                                                                                             |
| `zod`                                    | ^4.6.5          | form/URL/route-body schemas                                                         | keep; **`zod/mini` in client code** (ADR-019) — the full API cost 110 KiB gzip on the login page |
| `server-only`                            | ^0.0.1          | build error if server code reaches the client                                       | keep                                                                                             |
| `next-themes`                            | ^0.4.6          | only read by `sonner.tsx`; no provider; dark mode deferred                          | **remove** (W-005)                                                                               |
| `shadcn`                                 | ^4.21.0         | the CLI + `shadcn/tailwind.css` imported at build time                              | **move to devDependencies** (W-005)                                                              |

## Dev dependencies

| Package                                                         | Why                                                                                          | Verdict                                                         |
| --------------------------------------------------------------- | -------------------------------------------------------------------------------------------- | --------------------------------------------------------------- |
| `typescript`, `@types/*`                                        | types                                                                                        | keep                                                            |
| `eslint`, `eslint-config-next`                                  | lint; brings `eslint-plugin-import`, `jsx-a11y`, `react`, `react-hooks`, `typescript-eslint` | keep; boundary rules use the bundled `import/` plugin (ADR-011) |
| `prettier`                                                      | formatting                                                                                   | keep; add a config (W-001)                                      |
| `tailwindcss`, `@tailwindcss/postcss`                           | styling                                                                                      | keep                                                            |
| `babel-plugin-react-compiler`                                   | React Compiler (`reactCompiler: true`)                                                       | keep (ADR-006)                                                  |
| `openapi-typescript`                                            | generates `schema.d.ts`                                                                      | keep                                                            |
| `vitest`, `@vitejs/plugin-react`, `jsdom`, `@testing-library/*` | unit/component tests                                                                         | keep                                                            |
| `@playwright/test`                                              | E2E                                                                                          | keep; first used in W-026                                       |

## Checklist before adding a package (rule K1)

Write the answers in the task file and ask the owner before adding any **runtime** dependency:

1. **Need** — what problem, and why the platform (browser, React, Next) or an existing dependency
   cannot solve it.
2. **Size** — gzip cost on the pages that load it (measure with the W-077 script).
3. **Maintenance** — maintainer, release cadence, open security advisories, download trend.
4. **Overlap** — does it duplicate something we have (two date libraries, two form libraries)?
5. **Exit** — how hard is it to remove later; is it isolated behind one module?

Not needed, by decision: a decimal library (`BigInt` fixed-point in `domain/decimal.ts`, ADR-018)
and a date library (`Intl` with the organization timezone, ADR-020).
