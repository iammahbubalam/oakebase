# Object templates

What `pnpm new:object <area>/<object> --view <XxxView>` writes. `feature/` lands in
`src/features/<area>/<object>/`, `route/` in the object's route folder (`ROUTE_ROOT` in
`features.config.mjs`). Placeholders: `{{area}}`, `{{object}}`, `{{Object}}`, `{{objectCamel}}`,
`{{title}}`, `{{View}}`, `{{Entity}}`, `{{route}}`, `{{routeDir}}`.

Each template here compiles against what exists today. The task that builds a piece of shared
infrastructure adds its template next to these, so every new object gets it from then on:

| Template                                               | Added by                          |
| ------------------------------------------------------ | --------------------------------- |
| `feature/loaders.ts` (server API client)               | W-007                             |
| `feature/policies.ts` (`can()`)                        | W-010                             |
| `feature/queries.ts` (cursor lists on the key factory) | W-012 / W-014                     |
| `feature/mutations.ts` (Idempotency-Key, If-Match)     | W-013                             |
| `feature/schemas.ts` (form and URL filter schemas)     | W-015 / W-017                     |
| `route/[id]/page.tsx`, `route/new/page.tsx`            | W-028 / W-029 (reference feature) |

`pnpm new:object:check` generates a probe object, lints and type-checks it, and removes it — so a
template that breaks a rule fails `pnpm check`.
