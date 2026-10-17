import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { allPages } from "@/data/api/all-pages";
import { ApiError, isApiError } from "@/data/api/errors";
import type { PickerOption } from "@/components/patterns/option-picker.client";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { customersKeys } from "./keys";
import {
  toCustomerAddressRow,
  toCustomerContactRow,
  toCustomerDetail,
  toCustomerInteractionRow,
  toCustomerOption,
  toCustomerRow,
  type CustomerAddressRow,
  type CustomerContactRow,
  type CustomerRow,
} from "./mappers";
import type { CustomerFilters } from "./schemas";

async function loadCustomersPage(
  organizationId: string,
  filters: CustomerFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<CustomerRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/customers", {
      params: { query: { organizationId, q: filters.q, stage: filters.stage, cursor, limit } },
    }),
  );
  return { items: page.items.map(toCustomerRow), nextCursor: page.nextCursor };
}

/** The customers list's first page for these filters, prefetched under its key. */
export async function loadCustomersScreen(organizationId: string, filters: CustomerFilters) {
  return prefetched((client) =>
    prefetchCursorList(client, customersKeys.list(organizationId, filters), (cursor, limit) =>
      loadCustomersPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One customer; another organization's customer is "not found" here (rule F5). */
export async function loadCustomer(organizationId: string, id: string) {
  const view = await unwrap(serverApi.GET("/api/v1/customers/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "CUSTOMER.NOT_FOUND", message: "Customer not found" });
  }
  return toCustomerDetail(view);
}

export async function loadCustomerAddresses(customerId: string): Promise<CustomerAddressRow[]> {
  const addresses = await unwrap(
    serverApi.GET("/api/v1/customers/{customerId}/addresses", {
      params: { path: { customerId } },
    }),
  );
  return addresses.map(toCustomerAddressRow);
}

export async function loadCustomerContacts(customerId: string): Promise<CustomerContactRow[]> {
  const contacts = await unwrap(
    serverApi.GET("/api/v1/customers/{customerId}/contacts", {
      params: { path: { customerId } },
    }),
  );
  return contacts.map(toCustomerContactRow);
}

export async function loadCustomerInteractions(
  organizationId: string,
  customerId: string,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(
      client,
      customersKeys.interactions(organizationId, customerId),
      async (cursor, limit) => {
        const page = await unwrap(
          serverApi.GET("/api/v1/customers/{customerId}/interactions", {
            params: { path: { customerId }, query: { cursor, limit } },
          }),
        );
        return {
          items: (page.items ?? []).map(toCustomerInteractionRow),
          nextCursor: page.nextCursor ?? null,
        };
      },
    ),
  );
}

/**
 * The one customer a form or filter already stands for (`?customerId=` in the URL, a prefilled order), as the picker
 * shows it — one read, not a list. Unknown, another organization's or not readable by this person → `undefined`:
 * the picker then starts empty rather than showing an id.
 */
export async function loadCustomerOption(
  organizationId: string,
  id: string,
): Promise<PickerOption | undefined> {
  try {
    const view = await unwrap(serverApi.GET("/api/v1/customers/{id}", { params: { path: { id } } }));
    if (view.organizationId !== organizationId) return undefined; // another organization's customer is "not found" (rule F5)
    return toCustomerOption(view);
  } catch (error) {
    if (isApiError(error) && (error.category === "not_found" || error.category === "forbidden"))
      return undefined;
    throw error;
  }
}

/** An active customer as a picker offers it: code, name and phone (a phone typed whole selects it), read whole. */
export type CustomerOption = { id: string; code: string; name: string; phone: string | null };

export async function loadCustomerOptions(organizationId: string): Promise<CustomerOption[]> {
  const customers = await allPages((cursor) =>
    serverApi.GET("/api/v1/customers", { params: { query: { organizationId, cursor, limit: 200 } } }),
  );
  return customers
    .filter((customer) => customer.status === "ACTIVE")
    .map((customer) => ({
      id: customer.id,
      code: customer.code,
      name: customer.name,
      phone: customer.phone ?? null,
    }))
    .sort((a, b) => a.name.localeCompare(b.name));
}

/** Every customer, archived ones too, as a filter offers them (see `loadSupplierFilterOptions`). */
export async function loadCustomerFilterOptions(
  organizationId: string,
): Promise<{ id: string; label: string }[]> {
  const customers = await allPages((cursor) =>
    serverApi.GET("/api/v1/customers", { params: { query: { organizationId, cursor, limit: 200 } } }),
  );
  return customers
    .map((customer) => ({ id: customer.id, label: customer.name }))
    .sort((a, b) => a.label.localeCompare(b.label));
}
