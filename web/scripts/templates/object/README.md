# Object templates

What `pnpm new:object <area>/<object> --view <XxxView>` writes. `feature/` lands in
`src/features/<area>/<object>/`, `route/` in the object's route folder (`ROUTE_ROOT` in
`features.config.mjs`). Placeholders: `{{area}}`, `{{object}}`, `{{Object}}`, `{{objectCamel}}`,
`{{title}}`, `{{View}}`, `{{Entity}}`, `{{route}}`, `{{routeDir}}`.

Each template here compiles against what exists today, and is proven on a real screen before it
becomes a template (rule B7). The shared pieces they build on exist already — `serverApi` (W-007),
`can()` (W-010), `orgKey`/`prefetched` (W-012), `useApiMutation` (W-013), `useCursorList`
(W-014), `parseSearchParams` (W-015), and for forms `useSubmitForm` + `data/forms/fields.ts` with
`FormField`, `FormActions`, `StaleBanner`, `CodeInput` (`docs/web/architecture/ui-ux-patterns.md` → Forms). The Products reference feature uses them first, and its files
become the next templates:

| Template                                                                   | From                                                         |
| -------------------------------------------------------------------------- | ------------------------------------------------------------ |
| `feature/loaders.ts`, `feature/queries.ts`, `route/page.tsx` with prefetch | W-027 (products list)                                        |
| `route/[id]/page.tsx`                                                      | W-028 (product detail)                                       |
| `feature/schemas.ts`, `feature/mutations.ts`, `route/new/page.tsx`         | W-029 (create product)                                       |
| `feature/policies.ts`                                                      | W-029 / W-031 (the permission pairs are verified per object) |

`pnpm new:object:check` generates a probe object, lints and type-checks it, and removes it — so a
template that breaks a rule fails `pnpm check`.
