import { orgKey } from "@/data/query/keys";
import type { StockFilters } from "./schemas";

export const stocksKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "stock"),
  list: (organizationId: string, locationId: string, filters: StockFilters) =>
    [...stocksKeys.all(organizationId), locationId, "list", filters] as const,
};
