import "server-only";
import type { LocationChoice } from "@/components/patterns/location-options";
import { loadProductOptions } from "@/features/catalog/server";
import type { Session } from "@/domain/access";
import { loadPlaceChoices } from "@/features/organization/server";
import { canAdjustAt } from "./policies";
import type { ProductAdjustmentOption } from "./mappers";

/**
 * The places this user may adjust and the active products for the adjustment form (products read whole, not one page).
 * The places follow the two keys (rule 18): see `loadPlaceChoices` — a place not set up to hold stock is shown disabled with the
 * reason, and a person who reads no place at all (only organization-wide grants, B-008) gets the stock picker's places.
 */
export async function loadAdjustmentReferences(
  session: Session,
  organizationId: string,
): Promise<{
  locations: LocationChoice[];
  products: ProductAdjustmentOption[];
}> {
  const [locations, products] = await Promise.all([
    loadPlaceChoices(organizationId, {
      capability: "HOLD_STOCK",
      notSetUp: "isn't set up to hold stock",
      permitted: (locationId) => canAdjustAt(session, organizationId, locationId),
    }),
    loadProductOptions(organizationId),
  ]);
  return {
    locations,
    products: products.map((p) => ({
      id: p.id,
      code: p.code,
      name: p.name,
      unit: p.unit,
      batchTracked: p.batchTracked,
    })),
  };
}
