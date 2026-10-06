import { orgKey } from "@/data/query/keys";

export const purchasingKeys = {
  all: (organizationId: string) => orgKey(organizationId, "purchasing", "orders"),
  list: (organizationId: string, status?: string) =>
    [...purchasingKeys.all(organizationId), "list", { status }] as const,
  detail: (organizationId: string, id: string) => [...purchasingKeys.all(organizationId), id] as const,
};
