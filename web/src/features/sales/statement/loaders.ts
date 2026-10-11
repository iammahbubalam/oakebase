import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import type { CustomerStatementLine } from "./mappers";
import type { CustomerStatementFilters } from "./schemas";

/**
 * A customer's invoices and receipts in date order. `filters` carry the range as instants (the route converts the
 * URL's dates with `dateRangeToInstants`). The backend answers 404 for a customer of another organization.
 */
export async function loadCustomerStatement(
  organizationId: string,
  customerId: string,
  filters?: CustomerStatementFilters,
): Promise<CustomerStatementLine[]> {
  return unwrap(
    serverApi.GET("/api/v1/customers/{customerId}/statement", {
      params: { path: { customerId }, query: { organizationId, from: filters?.from, to: filters?.to } },
    }),
  );
}
