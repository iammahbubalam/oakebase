import { orgKey } from "@/data/query/keys";

export const batchesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "batches"),
  list: (organizationId: string, productId: string, includeInactive: boolean = false) =>
    [...batchesKeys.all(organizationId), productId, "list", { includeInactive }] as const,
  detail: (organizationId: string, id: string) => [...batchesKeys.all(organizationId), "detail", id] as const,
};
