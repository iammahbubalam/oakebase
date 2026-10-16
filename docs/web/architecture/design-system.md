# Design system

**Status: ACCEPTED 2026-09-28** (decisions in `../decisions.md`). Visual direction: compact,
neutral, system font (ADR-022).

## Three layers

| Layer          | Folder                                                       | What it is                                                                                                                                                            | Rule                                                                        |
| -------------- | ------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------- |
| **Tokens**     | `app/globals.css` (`:root` CSS variables, Tailwind `@theme`) | colours, radius, spacing scale, font sizes, density                                                                                                                   | one source; components use tokens, never raw hex                            |
| **Primitives** | `components/ui/`                                             | shadcn components on Base UI: Button, Input, Label, Card, Table, Dialog, DropdownMenu, Badge, Skeleton, Separator, Alert, Toaster (today)                             | one canonical primitive per job (rule H1); they own accessibility (rule H2) |
| **Patterns**   | `components/patterns/`                                       | Oakebase-shaped compositions used by ≥ 2 features: PageHeader, EmptyState, ErrorState, NoPermission, LoadMoreTable, FormField, ConfirmDialog, MoneyText, DateTimeText | created on the second real use (rule B7)                                    |

Feature-specific UI (`SalesOrderLinesEditor`) stays in its feature until a second feature needs it.

## Tokens

- **Colours:** shadcn's neutral OKLCH palette today (`globals.css:51-84`), light only (dark mode
  deferred, `BACKLOG.md`). Semantic tokens only in components: `bg-primary`, `text-muted-foreground`,
  `text-destructive`. Status colours (draft / confirmed / delivered / cancelled…) are added as
  semantic tokens in W-021, not as ad-hoc classes.
- **Typography:** one sans family. **Bug today:** `globals.css:10` maps `--font-sans` to itself, so
  the Geist font the layout loads is never used. Also `next/font/google` needs the internet at build
  time. W-016 fixes both with the system font stack (ADR-022).
- **Numbers:** tabular figures (`font-variant-numeric: tabular-nums`) for every money, quantity and
  date column, right-aligned, so columns line up.
- **Density:** ERP screens are read and scanned all day; compact default
  (32 px controls, 36 px table rows) — ADR-022.

## Primitives to add, when a task first needs them

Select, Textarea, Checkbox, Radio group, Tabs, Tooltip, Popover, Combobox (searchable picker for
products/customers, on the backend's `?q=` search), Date input (ADR-020), Sheet (the sidebar on
small screens). Added with `pnpm dlx shadcn add <name>` into `components/ui`, reviewed like our own
code.

## What must NOT become a component

- A "universal table" that takes columns as config and grows mode flags (rule B7/H3). Tables are
  composed from `Table` parts per screen; the shared piece is only the load-more footer and the
  loading/empty/error rows.
- A "universal form" or form generator from the OpenAPI schema. Forms are written per screen with
  `FormField` wiring; the schema is too thin (no labels, no field order) to drive UI.
- A workflow/state-machine component. Document commands are explicit buttons per status.
- Wrappers that only rename a primitive (`<AppButton>` around `<Button>`).
- Anything with more than ~8 props or a `mode` flag — discuss first (rule H3).

## Accessibility baseline (every primitive and pattern)

- Keyboard: everything reachable with Tab; visible focus ring (`focus-visible` tokens exist in
  `button.tsx`); Escape closes dialogs/menus (Base UI provides it).
- Labels: every input has a `<Label>`; errors are linked with `aria-describedby` and announced
  (`aria-live="polite"`) — built into `FormField`.
- Colour is never the only signal: status badges carry text.
- `eslint-plugin-jsx-a11y` is active through `eslint-config-next`.
