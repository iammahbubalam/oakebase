import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { loadWarehouses } from "@/features/organization/server";
import type { ProductAdjustmentOption, WarehouseAdjustmentOption } from "./mappers";

export async function loadAdjustmentReferences(organizationId: string): Promise<{
  warehouses: WarehouseAdjustmentOption[];
  products: ProductAdjustmentOption[];
}> {
  const [warehouses, productsPage, uomsPage] = await Promise.all([
    loadWarehouses(organizationId),
    unwrap(
      serverApi.GET("/api/v1/products", {
        params: { query: { organizationId, limit: 200 } },
      }),
    ),
    unwrap(
      serverApi.GET("/api/v1/uoms", {
        params: { query: { limit: 200 } },
      }),
    ),
  ]);

  const uomLookup = Object.fromEntries(uomsPage.items.map((u) => [u.id, u.code]));

  const activeProducts = productsPage.items
    .filter((p) => p.status === "ACTIVE")
    .map((p) => ({
      id: p.id,
      code: p.code,
      name: p.name,
      unit: uomLookup[p.baseUomId] ?? "—",
      batchTracked: p.batchTracked,
    }))
    .sort((a, b) => a.code.localeCompare(b.code));

  const warehouseOptions = warehouses.map((w) => ({
    id: w.id,
    code: w.code,
    name: w.name,
  }));

  return {
    warehouses: warehouseOptions,
    products: activeProducts,
  };
}
