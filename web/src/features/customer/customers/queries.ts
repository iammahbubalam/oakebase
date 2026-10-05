import { api, unwrap } from "@/data/api/browser";
import type { FetchPage } from "@/data/query/cursor-list";
import {
  toCustomerInteractionRow,
  toCustomerRow,
  type CustomerInteractionRow,
  type CustomerRow,
} from "./mappers";
import type { CustomerFilters } from "./schemas";

export function fetchCustomersPage(organizationId: string, filters: CustomerFilters): FetchPage<CustomerRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/customers", {
        params: { query: { organizationId, q: filters.q, stage: filters.stage, cursor, limit } },
      }),
    );
    return { items: page.items.map(toCustomerRow), nextCursor: page.nextCursor };
  };
}

/** The counter's phone lookup: the customer, or an ApiError `not_found` (CUSTOMER.NOT_FOUND). */
export async function lookupCustomerByPhone(organizationId: string, phone: string) {
  return unwrap(api.GET("/api/v1/customers/lookup", { params: { query: { organizationId, phone } } }));
}

export function fetchCustomerInteractionsPage(customerId: string): FetchPage<CustomerInteractionRow> {
  return async (cursor, limit) => {
    const page = await unwrap(
      api.GET("/api/v1/customers/{customerId}/interactions", {
        params: { path: { customerId }, query: { cursor, limit } },
      }),
    );
    return { items: (page.items ?? []).map(toCustomerInteractionRow), nextCursor: page.nextCursor ?? null };
  };
}
