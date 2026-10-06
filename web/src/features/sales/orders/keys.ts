import { orgKey } from "@/data/query/keys";

export const salesOrdersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "sales", "orders"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...salesOrdersKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) => [...salesOrdersKeys.all(organizationId), id] as const,
};
