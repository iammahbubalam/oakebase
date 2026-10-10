import { orgKey } from "@/data/query/keys";
import type { SalesOrderFilters } from "./schemas";

export const salesOrdersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "sales", "orders"),
  list: (organizationId: string, filters: SalesOrderFilters = {}) =>
    [
      ...salesOrdersKeys.all(organizationId),
      "list",
      Object.fromEntries(Object.entries(filters).filter(([, value]) => value !== undefined)),
    ] as const,
  detail: (organizationId: string, id: string) => [...salesOrdersKeys.all(organizationId), id] as const,
};
