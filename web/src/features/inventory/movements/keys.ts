import { orgKey } from "@/data/query/keys";

/**
 * Cache keys for stock movements.
 */
export const movementsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "movements"),
  list: (organizationId: string, locationId: string, filters: object) =>
    [...movementsKeys.all(organizationId), locationId, "list", filters] as const,
};
