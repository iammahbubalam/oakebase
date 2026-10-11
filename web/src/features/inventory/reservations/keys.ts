import { orgKey } from "@/data/query/keys";

/** Cache keys for stock reservations (rule D5). */
export const reservationsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "reservations"),
  list: (organizationId: string, warehouseId: string, filters: object) =>
    [...reservationsKeys.all(organizationId), warehouseId, "list", filters] as const,
};
