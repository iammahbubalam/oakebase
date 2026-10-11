import "server-only";
import { allPages } from "@/data/api/all-pages";
import { ApiError } from "@/data/api/errors";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { paymentsKeys } from "./keys";
import {
  directPurchaseToPayable,
  invoiceToPayable,
  isOpen,
  toSupplierPaymentDetail,
  toSupplierPaymentRow,
  type PayableDocument,
  type PaidDocumentType,
  type SupplierPaymentDetail,
  type SupplierPaymentRow,
} from "./mappers";

async function loadSupplierPaymentsPage(
  organizationId: string,
  filters: { supplierId?: string; branchId?: string; from?: string; to?: string } | undefined,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<SupplierPaymentRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/supplier-payments", {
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
  return { items: page.items.map(toSupplierPaymentRow), nextCursor: page.nextCursor };
}

export async function loadSupplierPaymentsScreen(
  organizationId: string,
  filters?: { supplierId?: string; branchId?: string; from?: string; to?: string },
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, paymentsKeys.list(organizationId, filters), (cursor, limit) =>
      loadSupplierPaymentsPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One document; another organization's reads as not found here (rule F5). */
export async function loadSupplierPaymentDetail(
  organizationId: string,
  id: string,
): Promise<SupplierPaymentDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/supplier-payments/{id}", {
      params: { path: { id } },
    }),
  );
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, {
      code: "PURCHASING.SUPPLIER_PAYMENT_NOT_FOUND",
      message: "Supplier payment not found",
    });
  }
  return toSupplierPaymentDetail(view);
}

/** One document to pay (another organization's reads as not found). */
export async function loadPayableDocument(
  organizationId: string,
  type: PaidDocumentType,
  id: string,
): Promise<PayableDocument> {
  const view =
    type === "SUPPLIER_INVOICE"
      ? await unwrap(serverApi.GET("/api/v1/supplier-invoices/{id}", { params: { path: { id } } }))
      : await unwrap(serverApi.GET("/api/v1/direct-purchases/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "PURCHASING.PAID_DOCUMENT_NOT_FOUND", message: "Document not found" });
  }
  return "invoiceNo" in view ? invoiceToPayable(view) : directPurchaseToPayable(view);
}

/**
 * Everything still owed — supplier invoices and direct purchases — oldest first, optionally one supplier's. The
 * backend cannot filter by payment status yet (F-005), so this reads the documents and keeps the unpaid ones; past the
 * page limit it fails with `WEB.LIST_TOO_LONG` and the page asks for a supplier.
 */
export async function loadOpenPayables(
  organizationId: string,
  supplierId?: string,
): Promise<PayableDocument[]> {
  const [invoices, purchases] = await Promise.all([
    allPages((cursor) =>
      serverApi.GET("/api/v1/supplier-invoices", {
        params: { query: { organizationId, supplierId, cursor, limit: 200 } },
      }),
    ),
    allPages((cursor) =>
      serverApi.GET("/api/v1/direct-purchases", {
        params: { query: { organizationId, supplierId, cursor, limit: 200 } },
      }),
    ),
  ]);
  return [...invoices.map(invoiceToPayable), ...purchases.map(directPurchaseToPayable)]
    .filter(isOpen)
    .sort((a, b) => a.occurredAt.localeCompare(b.occurredAt));
}
