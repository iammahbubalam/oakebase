import { orgKey } from "@/data/query/keys";

export const transfersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "inventory", "transfers"),
  balances: (organizationId: string) => orgKey(organizationId, "inventory", "balances"),
  movements: (organizationId: string) => orgKey(organizationId, "inventory", "movements"),
};
