import "server-only";
import { allPages } from "@/data/api/all-pages";
import { ApiError } from "@/data/api/errors";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { invoicesKeys } from "./keys";
import {
  toInvoiceableReceipt,
  toSupplierInvoiceDetail,
  toSupplierInvoiceRow,
  type InvoiceableReceipt,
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

/** One document; another organization's reads as not found here (rule F5). */
export async function loadSupplierInvoiceDetail(
  organizationId: string,
  id: string,
): Promise<SupplierInvoiceDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/supplier-invoices/{id}", {
      params: { path: { id } },
    }),
  );
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, {
      code: "PURCHASING.SUPPLIER_INVOICE_NOT_FOUND",
      message: "Supplier invoice not found",
    });
  }
  return toSupplierInvoiceDetail(view);
}

/**
 * The receipt an invoice is recorded against (another organization's reads as not found). A reversal
 * document cannot be invoiced; it reads as not found too, so the form is never shown for one.
 */
export async function loadInvoiceContext(
  organizationId: string,
  receiptId: string,
): Promise<InvoiceableReceipt> {
  const view = await unwrap(
    serverApi.GET("/api/v1/goods-receipts/{id}", { params: { path: { id: receiptId } } }),
  );
  if (view.organizationId !== organizationId || view.reversalOfId) {
    throw new ApiError(404, { code: "PURCHASING.GRN_NOT_FOUND", message: "Goods receipt not found" });
  }
  return toInvoiceableReceipt(view);
}

/**
 * Receipts that can be invoiced, newest first (reversals are left out), optionally one supplier's. Whether one is
 * already billed is the backend's call (F-006). Without a supplier this reads every receipt — a list that is too long
 * fails with `WEB.LIST_TOO_LONG` and the page asks for a supplier.
 */
export async function loadInvoiceableReceipts(
  organizationId: string,
  supplierId?: string,
): Promise<InvoiceableReceipt[]> {
  const receipts = await allPages((cursor) =>
    serverApi.GET("/api/v1/goods-receipts", {
      params: { query: { organizationId, supplierId, cursor, limit: 200 } },
    }),
  );
  return receipts
    .filter((receipt) => !receipt.reversalOfId)
    .map(toInvoiceableReceipt)
    .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt));
}
