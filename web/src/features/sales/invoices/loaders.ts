import "server-only";
import { paymentStatusQuery } from "@/domain/payment-status";
import type { DehydratedState } from "@tanstack/react-query";
import { allPages } from "@/data/api/all-pages";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { loadBaseUnitCodes } from "@/features/catalog/server";
import { toDeliveryRow, type DeliveryRow } from "../deliveries/mappers";
import { salesInvoicesKeys } from "./keys";
import {
  toInvoiceableDelivery,
  toSalesInvoiceRow,
  type InvoiceableDelivery,
  type SalesInvoiceDetail,
  type SalesInvoiceRow,
} from "./mappers";
import type { SalesInvoiceFilters } from "./schemas";

async function loadSalesInvoicesPage(
  organizationId: string,
  filters: SalesInvoiceFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<SalesInvoiceRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/sales-invoices", {
      params: {
        query: {
          organizationId,
          ...filters,
          paymentStatus: paymentStatusQuery(filters.paymentStatus),
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toSalesInvoiceRow), nextCursor: page.nextCursor };
}

/** The invoices list's first page for these filters, prefetched under its key. */
export async function loadSalesInvoicesScreen(
  organizationId: string,
  filters: SalesInvoiceFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, salesInvoicesKeys.list(organizationId, filters), (cursor, limit) =>
      loadSalesInvoicesPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One invoice; another organization's reads as not found here (rule F5). */
export async function loadSalesInvoiceDetail(
  organizationId: string,
  id: string,
): Promise<SalesInvoiceDetail> {
  const view = await unwrap(serverApi.GET("/api/v1/sales-invoices/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "SALES.SALES_INVOICE_NOT_FOUND", message: "Sales invoice not found" });
  }
  return view;
}

/**
 * The delivery an invoice is recorded against, with the order's price for each line (another organization's
 * delivery, and a reversal, read as not found — the form is never shown for them).
 */
export async function loadInvoiceContext(
  organizationId: string,
  deliveryId: string,
): Promise<InvoiceableDelivery> {
  const delivery = await unwrap(
    serverApi.GET("/api/v1/deliveries/{id}", { params: { path: { id: deliveryId } } }),
  );
  if (delivery.organizationId !== organizationId || delivery.reversalOfId) {
    throw new ApiError(404, { code: "SALES.DELIVERY_NOT_FOUND", message: "Delivery not found" });
  }
  const order = await unwrap(
    serverApi.GET("/api/v1/sales-orders/{id}", { params: { path: { id: delivery.salesOrderId } } }),
  );
  const prices = new Map(order.lines.map((line) => [line.id, line.unitPrice ?? "0.0000"]));
  const baseUnits = await loadBaseUnitCodes(delivery.lines.map((line) => line.productId));
  return toInvoiceableDelivery(delivery, (lineId) => prices.get(lineId) ?? "0.0000", baseUnits);
}

/**
 * Deliveries that can still be invoiced (not yet, or only partly, invoiced), newest first, optionally one customer's.
 * The backend filters by invoice status (F-006), so a long history costs nothing; reversed deliveries are never offered.
 */
export async function loadInvoiceableDeliveries(
  organizationId: string,
  customerId?: string,
): Promise<DeliveryRow[]> {
  const deliveries = await allPages((cursor) =>
    serverApi.GET("/api/v1/deliveries", {
      params: {
        query: {
          organizationId,
          customerId,
          invoiceStatus: ["NOT_INVOICED", "PARTIALLY_INVOICED"],
          cursor,
          limit: 200,
        },
      },
    }),
  );
  return deliveries
    .filter((delivery) => !delivery.reversalOfId)
    .map(toDeliveryRow)
    .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt));
}
