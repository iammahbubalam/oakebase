import { orgKey } from "@/data/query/keys";
import type { ProductFilters } from "./schemas";

/**
 * Cache keys for products. Every key starts with the organization (`orgKey`), so switching company
 * can never show another company's rows (rule D5); the list key carries the search.
 */
export const productsKeys = {
  all: (organizationId: string) => orgKey(organizationId, "catalog", "products"),
  list: (organizationId: string, filters: ProductFilters = {}) =>
    [...productsKeys.all(organizationId), "list", filters.q ? { q: filters.q } : {}] as const,
  /** A picker's search (its own text is added by the picker); `activeOnly` is part of the key, so forms and filters never share answers. */
  search: (organizationId: string, activeOnly: boolean) =>
    [...productsKeys.all(organizationId), "search", { activeOnly }] as const,
  /** A product's unit conversions (read by the unit choice on document lines). */
  conversions: (organizationId: string, productId: string) =>
    [...productsKeys.all(organizationId), "conversions", productId] as const,
  /** One product's code and name, for a row that only knows its id (`ProductName`). */
  name: (organizationId: string, id: string) => [...productsKeys.all(organizationId), "name", id] as const,
  detail: (organizationId: string, id: string) =>
    [...productsKeys.all(organizationId), "detail", id] as const,
};
