import { orgKey } from "@/data/query/keys";

export const directPurchasesKeys = {
  all: (organizationId: string) => orgKey(organizationId, "purchasing", "direct"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...directPurchasesKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) => [...directPurchasesKeys.all(organizationId), id] as const,
};
