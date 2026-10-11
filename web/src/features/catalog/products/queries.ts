import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import { toProductRow, type ProductLookups, type ProductRow } from "./mappers";
import type { ProductFilters } from "./schemas";

/** One page of products from the browser (through the proxy), mapped exactly like the server's. */
export function fetchProductsPage(
  organizationId: string,
  filters: ProductFilters,
  lookups: ProductLookups,
): FetchPage<ProductRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/products", { params: { query: { organizationId, q: filters.q, cursor, limit } } }),
    );
    return { items: page.items.map((p) => toProductRow(p, lookups)), nextCursor: page.nextCursor };
  };
}

/** A product's unit conversions, as the unit choice on a document line reads them. */
export async function fetchProductConversions(productId: string) {
  return unwrap(api.GET("/api/v1/products/{productId}/conversions", { params: { path: { productId } } }));
}
