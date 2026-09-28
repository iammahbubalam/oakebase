import {
  BookOpenIcon,
  Building2Icon,
  HandCoinsIcon,
  HomeIcon,
  PackageIcon,
  ShoppingCartIcon,
  TagsIcon,
  TruckIcon,
  UsersIcon,
  WarehouseIcon,
  type LucideIcon,
} from "lucide-react";

/**
 * The menu contract between the shell and the business areas. Each area declares its own entries in
 * `features/<area>/manifest.ts`; `features/registry.ts` collects them in business order. The shell
 * knows nothing about the areas themselves — it only renders these entries.
 *
 * Plain data only (no functions, no components), so entries can cross from the server layout to
 * the client sidebar. Icons are named here and resolved by the shell.
 */
export const MENU_ICONS = {
  home: HomeIcon,
  sales: ShoppingCartIcon,
  purchasing: TruckIcon,
  inventory: WarehouseIcon,
  customers: UsersIcon,
  suppliers: HandCoinsIcon,
  products: PackageIcon,
  catalog: TagsIcon,
  accounting: BookOpenIcon,
  organization: Building2Icon,
  users: UsersIcon,
} satisfies Record<string, LucideIcon>;

export type MenuIconName = keyof typeof MENU_ICONS;

export type MenuEntry = {
  /** URL path, e.g. `/sales` or `/catalog/products`. */
  href: string;
  label: string;
  icon: MenuIconName;
  /** Shown only to users holding this permission somewhere (docs/core/api/permission-catalog.md). */
  permission?: string;
  /** `true` once the screen exists; until then the route shows a "coming soon" placeholder. */
  ready?: boolean;
  description: string;
};

/** What every `features/<area>/manifest.ts` exports. */
export type AreaManifest = {
  /** The backend module this area mirrors (CLAUDE.md module map). */
  area: string;
  menu: MenuEntry[];
};

/** Home is part of the shell, not of any area. */
export const HOME_ENTRY: MenuEntry = {
  href: "/",
  label: "Home",
  icon: "home",
  ready: true,
  description: "Overview",
};
