import { orgKey } from "@/data/query/keys";

/**
 * Cache keys for stock movements.
 */
export const movementsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "movements"),
  list: (organizationId: string, warehouseId: string, filters: object) =>
    [...movementsKeys.all(organizationId), warehouseId, "list", filters] as const,
};
