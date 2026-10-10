import { orgKey } from "@/data/query/keys";

/** Cache keys for customer receipts (rule D5: organization first). */
export const customerReceiptsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "sales", "receipts"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...customerReceiptsKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) =>
    [...customerReceiptsKeys.all(organizationId), "detail", id] as const,
};
