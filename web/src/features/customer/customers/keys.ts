import { orgKey } from "@/data/query/keys";
import type { CustomerFilters } from "./schemas";

/** Cache keys for customers, organization first (rule D5); the list key carries the filters. */
export const customersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "customer", "customers"),
  list: (organizationId: string, filters: CustomerFilters = {}) =>
    [
      ...customersKeys.all(organizationId),
      "list",
      { ...(filters.q ? { q: filters.q } : {}), ...(filters.stage ? { stage: filters.stage } : {}) },
    ] as const,
  /** A picker's search (its own text is added by the picker); `activeOnly` is part of the key, so forms and filters never share answers. */
  search: (organizationId: string, activeOnly: boolean) =>
    [...customersKeys.all(organizationId), "search", { activeOnly }] as const,
  addresses: (organizationId: string, customerId: string) =>
    [...customersKeys.all(organizationId), customerId, "addresses"] as const,
  contacts: (organizationId: string, customerId: string) =>
    [...customersKeys.all(organizationId), customerId, "contacts"] as const,
  interactions: (organizationId: string, customerId: string) =>
    [...customersKeys.all(organizationId), customerId, "interactions"] as const,
};
