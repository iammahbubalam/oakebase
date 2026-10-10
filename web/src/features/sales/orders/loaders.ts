import "server-only";
import type { DehydratedState } from "@tanstack/react-query";
import type { components } from "@/generated/schema";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { salesOrdersKeys } from "./keys";
import { toSalesOrderDetail, toSalesOrderRow, type SalesOrderDetail, type SalesOrderRow } from "./mappers";
import type { SalesOrderFilters } from "./schemas";

async function loadSalesOrdersPage(
  organizationId: string,
  filters: SalesOrderFilters | undefined,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<SalesOrderRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/sales-orders", {
      params: {
        query: {
          organizationId,
          warehouseId: filters?.warehouseId,
          customerId: filters?.customerId,
          status: filters?.status,
          from: filters?.from,
          to: filters?.to,
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toSalesOrderRow), nextCursor: page.nextCursor };
}

export async function loadSalesOrdersScreen(
  organizationId: string,
  filters?: SalesOrderFilters,
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(
      client,
      salesOrdersKeys.list(organizationId, filters as Record<string, string | undefined>),
      (cursor, limit) => loadSalesOrdersPage(organizationId, filters, cursor, limit),
    ),
  );
}

export async function loadSalesOrderDetail(id: string): Promise<SalesOrderDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/sales-orders/{id}", {
      params: { path: { id } },
    }),
  );
  return toSalesOrderDetail(view);
}

export type DueDelivery = components["schemas"]["DueDeliveryResponse"];

export async function loadDueDeliveries(organizationId: string, date: string): Promise<DueDelivery[]> {
  return unwrap(
    serverApi.GET("/api/v1/recurring-order-templates/due", {
      params: { query: { organizationId, date } },
    }),
  );
}
