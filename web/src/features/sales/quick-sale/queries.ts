import { api, unwrap } from "@/data/api/browser";
import { isApiError } from "@/data/api/errors";

/**
 * The list price of a product, or `null` when it has none. Used for a new customer at the counter, who has no
 * prices of their own yet. (A missing price is a 404 here, a 400 `SALES.PRICE_REQUIRED` on the suggestion endpoint.)
 */
export async function fetchListPrice(organizationId: string, productId: string): Promise<string | null> {
  try {
    const price = await unwrap(
      api.GET("/api/v1/products/{productId}/price", {
        params: { path: { productId }, query: { organizationId } },
      }),
    );
    return price.price;
  } catch (error) {
    if (isApiError(error) && error.category === "not_found") return null;
    throw error;
  }
}
