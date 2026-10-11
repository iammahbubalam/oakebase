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
  /** A product's unit conversions (read by the unit choice on document lines). */
  conversions: (organizationId: string, productId: string) =>
    [...productsKeys.all(organizationId), "conversions", productId] as const,
  detail: (organizationId: string, id: string) =>
    [...productsKeys.all(organizationId), "detail", id] as const,
};
