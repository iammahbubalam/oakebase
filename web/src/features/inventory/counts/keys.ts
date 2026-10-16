import { orgKey } from "@/data/query/keys";

export const countsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "counts"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...countsKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) => [...countsKeys.all(organizationId), "detail", id] as const,
  /** What posting a count changes besides itself: the balances and the ledger. */
  balances: (organizationId: string) => orgKey(organizationId, "inventory", "balances"),
  movements: (organizationId: string) => orgKey(organizationId, "inventory", "movements"),
};
