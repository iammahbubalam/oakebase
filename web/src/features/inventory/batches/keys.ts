import { orgKey } from "@/data/query/keys";

export const batchesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "batches"),
  list: (organizationId: string, productId: string, includeInactive: boolean = false) =>
    [...batchesKeys.all(organizationId), productId, "list", { includeInactive }] as const,
  /** A product's batches as a plain one-page query (the stock forms' batch select) — a different shape from the paged `list`, so a different key. */
  options: (organizationId: string, productId: string) =>
    [...batchesKeys.all(organizationId), productId, "options"] as const,
  detail: (organizationId: string, id: string) => [...batchesKeys.all(organizationId), "detail", id] as const,
};
