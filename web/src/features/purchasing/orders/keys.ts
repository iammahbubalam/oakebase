import { orgKey } from "@/data/query/keys";

export const purchasingKeys = {
  all: (organizationId: string) => orgKey(organizationId, "purchasing", "orders"),
  list: (organizationId: string, filters: { status?: string; q?: string; supplierId?: string } = {}) =>
    [
      ...purchasingKeys.all(organizationId),
      "list",
      Object.fromEntries(Object.entries(filters).filter(([, value]) => value !== undefined)),
    ] as const,
  detail: (organizationId: string, id: string) => [...purchasingKeys.all(organizationId), id] as const,
};
