import { orgKey } from "@/data/query/keys";

export const transfersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "transfers"),
  list: (organizationId: string, filters?: Record<string, string | undefined>) =>
    [...transfersKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) =>
    [...transfersKeys.all(organizationId), "detail", id] as const,
  /** What a transfer changes besides itself: the balances and the ledger. */
  balances: (organizationId: string) => orgKey(organizationId, "inventory", "balances"),
  movements: (organizationId: string) => orgKey(organizationId, "inventory", "movements"),
};
