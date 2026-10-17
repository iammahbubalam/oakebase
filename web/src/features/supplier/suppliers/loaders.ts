import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import type { PickerOption } from "@/components/patterns/option-picker.client";
import { ApiError, isApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { suppliersKeys } from "./keys";
import {
  toSupplierAddressRow,
  toSupplierContactRow,
  toSupplierDetail,
  toSupplierOption,
  toSupplierRow,
  type SupplierAddressRow,
  type SupplierContactRow,
  type SupplierDetail,
  type SupplierRow,
} from "./mappers";
import type { SupplierFilters } from "./schemas";

async function loadSuppliersPage(
  organizationId: string,
  filters: SupplierFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<SupplierRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/suppliers", {
      params: { query: { organizationId, q: filters.q, cursor, limit } },
    }),
  );
  return { items: page.items.map(toSupplierRow), nextCursor: page.nextCursor };
}

export async function loadSuppliersScreen(
  organizationId: string,
  filters: SupplierFilters = {},
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, suppliersKeys.list(organizationId, filters), (cursor, limit) =>
      loadSuppliersPage(organizationId, filters, cursor, limit),
    ),
  );
}

export async function loadSupplier(organizationId: string, id: string): Promise<SupplierDetail> {
  const view = await unwrap(serverApi.GET("/api/v1/suppliers/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "SUPPLIER.NOT_FOUND", message: "Supplier not found" });
  }
  return toSupplierDetail(view);
}

export async function loadSupplierAddresses(supplierId: string): Promise<SupplierAddressRow[]> {
  const addresses = await unwrap(
    serverApi.GET("/api/v1/suppliers/{supplierId}/addresses", {
      params: { path: { supplierId } },
    }),
  );
  return addresses.map(toSupplierAddressRow);
}

export async function loadSupplierContacts(supplierId: string): Promise<SupplierContactRow[]> {
  const contacts = await unwrap(
    serverApi.GET("/api/v1/suppliers/{supplierId}/contacts", {
      params: { path: { supplierId } },
    }),
  );
  return contacts.map(toSupplierContactRow);
}

/**
 * The one supplier a form or filter already stands for (`?supplierId=` in the URL, a prefilled order), as the picker
 * shows it — one read, not a list. Unknown, another organization's or not readable by this person → `undefined`:
 * the picker then starts empty rather than showing an id.
 */
export async function loadSupplierOption(
  organizationId: string,
  id: string,
): Promise<PickerOption | undefined> {
  try {
    const view = await unwrap(serverApi.GET("/api/v1/suppliers/{id}", { params: { path: { id } } }));
    if (view.organizationId !== organizationId) return undefined; // another organization's supplier is "not found" (rule F5)
    return toSupplierOption(view);
  } catch (error) {
    if (isApiError(error) && (error.category === "not_found" || error.category === "forbidden"))
      return undefined;
    throw error;
  }
}
