import { orgKey } from "@/data/query/keys";
import type { StockFilters } from "./schemas";

export const stocksKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "stock"),
  list: (organizationId: string, warehouseId: string, filters: StockFilters) =>
    [...stocksKeys.all(organizationId), warehouseId, "list", filters] as const,
};
