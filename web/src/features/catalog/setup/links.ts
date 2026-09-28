import { canAnywhere, type Session } from "@/domain/access";
import { Permission, type PermissionCode } from "@/generated/permissions";
import type { SetupLink } from "./components/catalog-setup-page";

const LINKS: (SetupLink & { permission: PermissionCode })[] = [
  {
    path: "/catalog/categories",
    title: "Categories",
    description: "Groups for products in this organization.",
    permission: Permission.CATALOG_CATEGORY_READ,
  },
  {
    path: "/catalog/units",
    title: "Units of measure",
    description: "How products are counted — shared by every organization.",
    permission: Permission.CATALOG_UOM_READ,
  },
  {
    path: "/catalog/tax-codes",
    title: "Tax codes",
    description: "VAT rates, recorded for later — shared by every organization.",
    permission: Permission.CATALOG_TAX_CODE_READ,
  },
];

/** The setup lists this user may open in this organization (hiding only — the backend decides). */
export function catalogSetupLinks(session: Session, organizationId: string): SetupLink[] {
  return LINKS.filter((l) => canAnywhere(session, l.permission, organizationId)).map(
    ({ path, title, description }) => ({ path, title, description }),
  );
}
