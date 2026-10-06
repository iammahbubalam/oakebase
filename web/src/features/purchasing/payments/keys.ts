import { orgKey } from "@/data/query/keys";

export const paymentsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "purchasing", "payments"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...paymentsKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) => [...paymentsKeys.all(organizationId), id] as const,
};
