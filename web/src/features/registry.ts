import { HOME_ENTRY, type AreaManifest, type MenuEntry } from "@/components/shell/menu";
import { canAnywhere, type Session } from "@/domain/access";
import { manifest as sales } from "@/features/sales/manifest";
import { manifest as purchasing } from "@/features/purchasing/manifest";
import { manifest as inventory } from "@/features/inventory/manifest";
import { manifest as customer } from "@/features/customer/manifest";
import { manifest as supplier } from "@/features/supplier/manifest";
import { manifest as catalog } from "@/features/catalog/manifest";
import { manifest as accounting } from "@/features/accounting/manifest";
import { manifest as organization } from "@/features/organization/manifest";
import { manifest as identity } from "@/features/identity/manifest";
import { manifest as audit } from "@/features/audit/manifest";

/**
 * Every area that has screens, in the order the business works through the day (ADR-013). Adding a
 * new area is one import and one line here; adding a screen to an existing area touches only that
 * area's `manifest.ts`.
 */
export const AREAS: AreaManifest[] = [
  sales,
  purchasing,
  inventory,
  customer,
  supplier,
  catalog,
  accounting,
  organization,
  identity,
  audit,
];

/** The full menu: Home, then every area's entries in business order. */
export const MENU: MenuEntry[] = [HOME_ENTRY, ...AREAS.flatMap((a) => a.menu)];

/**
 * The menu entries this user may see in this organization: those without a permission, and those
 * whose permission they hold anywhere in it. Hiding only — the backend decides (rule F3).
 */
export function visibleMenu(session: Session, organizationId: string): MenuEntry[] {
  return MENU.filter((entry) => {
    if (entry.superAdminOnly && !session.superAdmin) return false;
    if (!entry.permission) return true;
    const anyOf = Array.isArray(entry.permission) ? entry.permission : [entry.permission];
    return anyOf.some((permission) => canAnywhere(session, permission, organizationId));
  });
}
