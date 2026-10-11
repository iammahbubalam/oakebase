import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { ApiError } from "@/data/api/errors";
import { allPages } from "@/data/api/all-pages";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { suppliersKeys } from "./keys";
import {
  toSupplierAddressRow,
  toSupplierContactRow,
  toSupplierDetail,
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

/** Active suppliers for a picker (a new document is never raised against an archived one), read whole. */
export async function loadSupplierOptions(organizationId: string): Promise<{ id: string; name: string }[]> {
  const suppliers = await allPages((cursor) =>
    serverApi.GET("/api/v1/suppliers", { params: { query: { organizationId, cursor, limit: 200 } } }),
  );
  return suppliers
    .filter((supplier) => supplier.status === "ACTIVE")
    .map((supplier) => ({ id: supplier.id, name: supplier.name }))
    .sort((a, b) => a.name.localeCompare(b.name));
}

/** Every supplier, archived ones too, as a filter offers them: a list of old documents must be filterable by a supplier since archived. */
export async function loadSupplierFilterOptions(
  organizationId: string,
): Promise<{ id: string; label: string }[]> {
  const suppliers = await allPages((cursor) =>
    serverApi.GET("/api/v1/suppliers", { params: { query: { organizationId, cursor, limit: 200 } } }),
  );
  return suppliers
    .map((supplier) => ({ id: supplier.id, label: supplier.name }))
    .sort((a, b) => a.label.localeCompare(b.label));
}
