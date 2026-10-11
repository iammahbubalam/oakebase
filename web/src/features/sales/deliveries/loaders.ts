import "server-only";
import { invoiceStatusQuery } from "@/domain/invoice-status";
import type { DehydratedState } from "@tanstack/react-query";
import { allPages } from "@/data/api/all-pages";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { loadBaseUnitCodes } from "@/features/catalog/server";
import { toSalesOrderDetail, toSalesOrderRow, type SalesOrderRow } from "../orders/mappers";
import { deliveriesKeys } from "./keys";
import {
  reversalLinkOf,
  toDeliverableLines,
  toDeliveryDetail,
  toDeliveryRow,
  type DeliveryRow,
} from "./mappers";
import type { DeliveryFilters } from "./schemas";

async function loadDeliveriesPage(
  organizationId: string,
  filters: DeliveryFilters,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<DeliveryRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/deliveries", {
      params: {
        query: {
          organizationId,
          ...filters,
          invoiceStatus: invoiceStatusQuery(filters?.invoiceStatus),
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toDeliveryRow), nextCursor: page.nextCursor };
}

/** The deliveries list's first page for these filters, prefetched under its key. */
export async function loadDeliveriesScreen(
  organizationId: string,
  filters: DeliveryFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, deliveriesKeys.list(organizationId, filters), (cursor, limit) =>
      loadDeliveriesPage(organizationId, filters, cursor, limit),
    ),
  );
}

/**
 * One delivery (another organization's reads as not found here, rule F5) and how it relates to its
 * reversal, found among the same order's deliveries.
 */
export async function loadDeliveryDetail(organizationId: string, id: string) {
  const view = await unwrap(serverApi.GET("/api/v1/deliveries/{id}", { params: { path: { id } } }));
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "SALES.DELIVERY_NOT_FOUND", message: "Delivery not found" });
  }
  const siblings = await allPages((cursor) =>
    serverApi.GET("/api/v1/deliveries", {
      params: { query: { organizationId, salesOrderId: view.salesOrderId, cursor, limit: 200 } },
    }),
  );
  const baseUnits = await loadBaseUnitCodes(view.lines.map((line) => line.productId));
  return { delivery: toDeliveryDetail(view), reversal: reversalLinkOf(view, siblings), baseUnits };
}

/** The orders goods can still be delivered against: CONFIRMED and PARTIALLY_DELIVERED, oldest first. */
export async function loadDeliverableOrders(organizationId: string): Promise<SalesOrderRow[]> {
  const [confirmed, partial] = await Promise.all(
    (["CONFIRMED", "PARTIALLY_DELIVERED"] as const).map((status) =>
      allPages((cursor) =>
        serverApi.GET("/api/v1/sales-orders", {
          params: { query: { organizationId, status, cursor, limit: 200 } },
        }),
      ),
    ),
  );
  return [...(confirmed ?? []), ...(partial ?? [])]
    .sort((a, b) => a.occurredAt.localeCompare(b.occurredAt))
    .map(toSalesOrderRow);
}

/** What the deliver form needs for one order: the order (another organization's reads as not found) and its open lines. */
export async function loadDeliverContext(organizationId: string, salesOrderId: string) {
  const view = await unwrap(
    serverApi.GET("/api/v1/sales-orders/{id}", { params: { path: { id: salesOrderId } } }),
  );
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "SALES.SALES_ORDER_NOT_FOUND", message: "Sales order not found" });
  }
  const baseUnits = await loadBaseUnitCodes(view.lines.map((line) => line.productId));
  return { order: toSalesOrderDetail(view), lines: toDeliverableLines(view, baseUnits) };
}
