import { orgKey } from "@/data/query/keys";
import type { SupplierFilters } from "./schemas";

export const suppliersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "supplier", "suppliers"),
  list: (organizationId: string, filters?: SupplierFilters) =>
    [...suppliersKeys.all(organizationId), "list", filters ?? {}] as const,
  /** A picker's search (its own text is added by the picker); `activeOnly` is part of the key, so forms and filters never share answers. */
  search: (organizationId: string, activeOnly: boolean) =>
    [...suppliersKeys.all(organizationId), "search", { activeOnly }] as const,
  detail: (organizationId: string, id: string) => [...suppliersKeys.all(organizationId), id] as const,
  addresses: (organizationId: string, supplierId: string) =>
    [...suppliersKeys.all(organizationId), supplierId, "addresses"] as const,
  contacts: (organizationId: string, supplierId: string) =>
    [...suppliersKeys.all(organizationId), supplierId, "contacts"] as const,
};
