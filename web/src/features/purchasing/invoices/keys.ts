import { orgKey } from "@/data/query/keys";

export const invoicesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "purchasing", "invoices"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...invoicesKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) => [...invoicesKeys.all(organizationId), id] as const,
};
