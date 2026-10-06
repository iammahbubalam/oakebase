import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { invoicesKeys } from "./keys";
import {
  toSupplierInvoiceDetail,
  toSupplierInvoiceRow,
  type SupplierInvoiceDetail,
  type SupplierInvoiceRow,
} from "./mappers";

async function loadSupplierInvoicesPage(
  organizationId: string,
  filters: { supplierId?: string; branchId?: string; from?: string; to?: string } | undefined,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<SupplierInvoiceRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/supplier-invoices", {
      params: {
        query: {
          organizationId,
          supplierId: filters?.supplierId,
          branchId: filters?.branchId,
          from: filters?.from,
          to: filters?.to,
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toSupplierInvoiceRow), nextCursor: page.nextCursor };
}

export async function loadSupplierInvoicesScreen(
  organizationId: string,
  filters?: { supplierId?: string; branchId?: string; from?: string; to?: string },
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, invoicesKeys.list(organizationId, filters), (cursor, limit) =>
      loadSupplierInvoicesPage(organizationId, filters, cursor, limit),
    ),
  );
}

export async function loadSupplierInvoiceDetail(id: string): Promise<SupplierInvoiceDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/supplier-invoices/{id}", {
      params: { path: { id } },
    }),
  );
  return toSupplierInvoiceDetail(view);
}
