import "server-only";
import { loadProductOptions } from "@/features/catalog/server";
import { loadWarehouses } from "@/features/organization/server";
import type { ProductAdjustmentOption, WarehouseAdjustmentOption } from "./mappers";

/** Warehouses and active products for the adjustment and transfer forms (products read whole, not one page). */
export async function loadAdjustmentReferences(organizationId: string): Promise<{
  warehouses: WarehouseAdjustmentOption[];
  products: ProductAdjustmentOption[];
}> {
  const [warehouses, products] = await Promise.all([
    loadWarehouses(organizationId),
    loadProductOptions(organizationId),
  ]);
  return {
    warehouses: warehouses.map((w) => ({ id: w.id, code: w.code, name: w.name })),
    products: products.map((p) => ({
      id: p.id,
      code: p.code,
      name: p.name,
      unit: p.unit,
      batchTracked: p.batchTracked,
    })),
  };
}
