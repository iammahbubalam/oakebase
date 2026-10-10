import { orgKey } from "@/data/query/keys";

/** Cache keys for sales invoices (rule D5: organization first). */
export const salesInvoicesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "sales", "invoices"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...salesInvoicesKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) =>
    [...salesInvoicesKeys.all(organizationId), "detail", id] as const,
};
