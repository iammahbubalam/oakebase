import { orgKey } from "@/data/query/keys";

/** Cache keys for stock reservations (rule D5). */
export const reservationsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "reservations"),
  list: (organizationId: string, locationId: string, filters: object) =>
    [...reservationsKeys.all(organizationId), locationId, "list", filters] as const,
};
