import { orgKey } from "@/data/query/keys";
import type { SupplierFilters } from "./schemas";

export const suppliersKeys = {
  all: (organizationId: string) => orgKey(organizationId, "supplier", "suppliers"),
  list: (organizationId: string, filters?: SupplierFilters) =>
    [...suppliersKeys.all(organizationId), "list", filters ?? {}] as const,
  detail: (organizationId: string, id: string) => [...suppliersKeys.all(organizationId), id] as const,
  addresses: (organizationId: string, supplierId: string) =>
    [...suppliersKeys.all(organizationId), supplierId, "addresses"] as const,
  contacts: (organizationId: string, supplierId: string) =>
    [...suppliersKeys.all(organizationId), supplierId, "contacts"] as const,
};
