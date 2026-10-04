import { orgKey } from "@/data/query/keys";

/** Warehouses are a small server-rendered list; the key exists for invalidation (rule D5). */
export const warehousesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "organization", "warehouses"),
};
