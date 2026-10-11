import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import { allPages } from "@/data/api/all-pages";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { customerReceiptsKeys } from "./keys";
import {
  isOwed,
  toCustomerReceiptRow,
  toReceivableInvoice,
  type CustomerReceiptDetail,
  type CustomerReceiptRow,
  type ReceivableInvoice,
} from "./mappers";
import type { CustomerReceiptFilters } from "./schemas";

async function loadCustomerReceiptsPage(
  organizationId: string,
  filters: CustomerReceiptFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<CustomerReceiptRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/customer-receipts", {
      params: { query: { organizationId, ...filters, cursor, limit } },
    }),
  );
  return { items: page.items.map(toCustomerReceiptRow), nextCursor: page.nextCursor };
}

/** The receipts list's first page for these filters, prefetched under its key. */
export async function loadCustomerReceiptsScreen(
  organizationId: string,
  filters: CustomerReceiptFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, customerReceiptsKeys.list(organizationId, filters), (cursor, limit) =>
      loadCustomerReceiptsPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One receipt; another organization's reads as not found here (rule F5). */
export async function loadCustomerReceiptDetail(
  organizationId: string,
  id: string,
): Promise<CustomerReceiptDetail> {
  const view = await unwrap(serverApi.GET("/api/v1/customer-receipts/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, {
      code: "SALES.CUSTOMER_RECEIPT_NOT_FOUND",
      message: "Customer receipt not found",
    });
  }
  return view;
}

/** One invoice to receive money for (another organization's reads as not found). */
export async function loadReceivableInvoice(organizationId: string, id: string): Promise<ReceivableInvoice> {
  const view = await unwrap(serverApi.GET("/api/v1/sales-invoices/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "SALES.SALES_INVOICE_NOT_FOUND", message: "Sales invoice not found" });
  }
  return toReceivableInvoice(view);
}

/**
 * Every invoice still owed, oldest first, optionally one customer's. The backend filters by payment status
 * (F-005), so only what is owed is read; the unpaid check below stays as a safety net.
 */
export async function loadOpenReceivables(
  organizationId: string,
  customerId?: string,
): Promise<ReceivableInvoice[]> {
  const invoices = await allPages((cursor) =>
    serverApi.GET("/api/v1/sales-invoices", {
      params: {
        query: {
          organizationId,
          customerId,
          paymentStatus: ["UNPAID", "PARTIALLY_PAID"],
          cursor,
          limit: 200,
        },
      },
    }),
  );
  return invoices
    .map(toReceivableInvoice)
    .filter(isOwed)
    .sort((a, b) => a.occurredAt.localeCompare(b.occurredAt));
}
