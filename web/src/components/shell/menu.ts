import {
  BookOpenIcon,
  Building2Icon,
  HandCoinsIcon,
  HomeIcon,
  PackageIcon,
  ShoppingCartIcon,
  TagsIcon,
  TruckIcon,
  ShieldCheckIcon,
  UsersIcon,
  WarehouseIcon,
  type LucideIcon,
} from "lucide-react";
import type { Route } from "next";
import type { PermissionCode } from "@/generated/permissions";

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
  audit: ShieldCheckIcon,
} satisfies Record<string, LucideIcon>;

export type MenuIconName = keyof typeof MENU_ICONS;

export type MenuEntry = {
  /** URL path, e.g. `/sales` or `/catalog/products`. Built with `menuEntry()`, which checks it. */
  href: Route;
  label: string;
  icon: MenuIconName;
  /** Shown only to users holding this permission somewhere in the organization (`canAnywhere`). */
  permission?: PermissionCode;
  /** Shown to super administrators only (the audit log). */
  superAdminOnly?: boolean;
  /** `true` once the screen exists; until then the route shows a "coming soon" placeholder. */
  ready?: boolean;
  description: string;
};

/**
 * Builds a menu entry. `href` is checked at compile time against the app's real routes
 * (`typedRoutes`), so a typo in a manifest is a type error, not a dead link.
 */
export function menuEntry<H extends string>(entry: Omit<MenuEntry, "href"> & { href: Route<H> }): MenuEntry {
  // Route<H> has just been checked; widening it to the stored Route type is all this does.
  return { ...entry, href: entry.href as string as Route };
}

/** What every `features/<area>/manifest.ts` exports. */
export type AreaManifest = {
  /** The backend module this area mirrors (CLAUDE.md module map). */
  area: string;
  menu: MenuEntry[];
};

/** Home is part of the shell, not of any area. */
export const HOME_ENTRY: MenuEntry = menuEntry({
  href: "/",
  label: "Home",
  icon: "home",
  ready: true,
  description: "Overview",
});
