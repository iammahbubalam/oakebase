import { orgKey } from "@/data/query/keys";

export const stocksKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "stock"),
  list: (organizationId: string, warehouseId: string, filters: Record<string, string | boolean>) =>
    [...stocksKeys.all(organizationId), warehouseId, "list", filters] as const,
};
