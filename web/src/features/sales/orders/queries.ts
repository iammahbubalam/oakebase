import { api, unwrap } from "@/data/api/browser";
import { isApiError } from "@/data/api/errors";
import type { FetchPage } from "@/data/query/cursor-list";
import { toSalesOrderRow, type SalesOrderRow } from "./mappers";
import type { SalesOrderFilters } from "./schemas";

export function fetchSalesOrdersPage(
  organizationId: string,
  filters?: SalesOrderFilters,
): FetchPage<SalesOrderRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/sales-orders", {
        params: {
          query: {
            organizationId,
            q: filters?.q,
            customerId: filters?.customerId,
            locationId: filters?.locationId,
            orgUnitId: filters?.orgUnitId,
            status: filters?.status,
            cursor,
            limit,
          },
        },
      }),
    );
    return {
      items: page.items.map(toSalesOrderRow),
      nextCursor: page.nextCursor,
    };
  };
}

export type PriceSuggestion = { unitPrice: string; source: "CUSTOMER" | "CATALOG" } | null;

/**
 * The price the backend would use for this customer and product: their own price in force, else the
 * catalog's. `null` when the product has no price at all — the user then types one.
 */
export async function fetchPriceSuggestion(
  organizationId: string,
  customerId: string,
  productId: string,
  uomId: string,
): Promise<PriceSuggestion> {
  try {
    return await unwrap(
      api.GET("/api/v1/sales-prices/suggest", {
        params: { query: { organizationId, customerId, productId, uomId } },
      }),
    );
  } catch (error) {
    // "Neither the customer nor the catalog has a price" — the backend's `SALES.PRICE_REQUIRED` (core `CustomerPriceService.suggest`).
    if (isApiError(error) && (error.code === "SALES.PRICE_REQUIRED" || error.category === "not_found"))
      return null;
    throw error;
  }
}
