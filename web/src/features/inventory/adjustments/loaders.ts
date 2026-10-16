import "server-only";
import { loadProductOptions } from "@/features/catalog/server";
import type { Session } from "@/domain/access";
import { loadStockLocations } from "../locations/loaders";
import type { StockLocation } from "../locations/mappers";
import { canAdjustAt } from "./policies";
import type { ProductAdjustmentOption } from "./mappers";

/** The places this user may adjust and the active products for the adjustment form (products read whole, not one page). */
export async function loadAdjustmentReferences(
  session: Session,
  organizationId: string,
): Promise<{
  locations: StockLocation[];
  products: ProductAdjustmentOption[];
}> {
  const [locations, products] = await Promise.all([
    loadStockLocations(organizationId),
    loadProductOptions(organizationId),
  ]);
  return {
    locations: locations.filter((point) => canAdjustAt(session, organizationId, point.id)),
    products: products.map((p) => ({
      id: p.id,
      code: p.code,
      name: p.name,
      unit: p.unit,
      batchTracked: p.batchTracked,
    })),
  };
}
