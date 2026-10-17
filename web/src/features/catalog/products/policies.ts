import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

/** Create, edit and archive products: `CATALOG.PRODUCT_MANAGE` at the organization (ProductService). */
export function canManageProducts(session: Session, organizationId: string): boolean {
  return can(session, Permission.CATALOG_PRODUCT_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

/** See a product's selling price: `CATALOG.PRICE_READ` at the organization (PriceListService). */
export function canReadPrice(session: Session, organizationId: string): boolean {
  return can(session, Permission.CATALOG_PRICE_READ, { type: "ORGANIZATION", id: organizationId });
}

/** Set it: `CATALOG.PRICE_MANAGE` at the organization. */
export function canManagePrice(session: Session, organizationId: string): boolean {
  return can(session, Permission.CATALOG_PRICE_MANAGE, { type: "ORGANIZATION", id: organizationId });
}

/** Look products up (pickers and filters): `CATALOG.PRODUCT_READ` at the organization. */
export function canReadProducts(session: Session, organizationId: string): boolean {
  return can(session, Permission.CATALOG_PRODUCT_READ, { type: "ORGANIZATION", id: organizationId });
}
