import "server-only";
import type { LocationChoice } from "@/components/patterns/location-options";
import { loadProductOptions } from "@/features/catalog/server";
import type { Session } from "@/domain/access";
import { loadLocationOptions, locationChoices } from "@/features/organization/server";
import { loadStockLocations } from "../locations/loaders";
import { canAdjustAt } from "./policies";
import type { ProductAdjustmentOption } from "./mappers";

/**
 * The places this user may adjust and the active products for the adjustment form (products read whole, not one page).
 *
 * Two keys (rule 18): a place the person may not adjust is left out; one that is not set up to hold stock stays, disabled with the
 * reason, so they know where the fix is. That needs the places' abilities, which only the structure read carries; a person who
 * cannot read it (F-012) gets the stock picker's places instead — all of which hold stock by definition.
 */
export async function loadAdjustmentReferences(
  session: Session,
  organizationId: string,
): Promise<{
  locations: LocationChoice[];
  products: ProductAdjustmentOption[];
}> {
  const [stockPlaces, structure, products] = await Promise.all([
    loadStockLocations(organizationId),
    loadLocationOptions(organizationId).catch(() => []),
    loadProductOptions(organizationId),
  ]);
  const permitted = (locationId: string) => canAdjustAt(session, organizationId, locationId);
  return {
    locations:
      structure.length > 0
        ? locationChoices(structure, {
            capability: "HOLD_STOCK",
            notSetUp: "isn't set up to hold stock",
            permitted,
          })
        : stockPlaces.filter((place) => permitted(place.id)).map((p) => ({ id: p.id, label: p.label })),
    products: products.map((p) => ({
      id: p.id,
      code: p.code,
      name: p.name,
      unit: p.unit,
      batchTracked: p.batchTracked,
    })),
  };
}
