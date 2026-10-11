import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { toCustomerPriceRows, type CustomerPriceRow } from "./mappers";

/** A customer's whole price history (a bounded list: one row per price ever set), marked current / scheduled. */
export async function loadCustomerPrices(
  organizationId: string,
  customerId: string,
): Promise<CustomerPriceRow[]> {
  const prices = await unwrap(
    serverApi.GET("/api/v1/customer-prices", { params: { query: { organizationId, customerId } } }),
  );
  return toCustomerPriceRows(prices, new Date());
}
