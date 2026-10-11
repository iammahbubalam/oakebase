import "server-only";
import { loadBaseUnitCodes, loadProductOptions } from "@/features/catalog/server";
import { loadCustomerOptions } from "@/features/customer/server";
import { loadBranches, loadWarehouses } from "@/features/organization/server";
import type { DehydratedState } from "@tanstack/react-query";
import type { components } from "@/generated/schema";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { salesOrdersKeys } from "./keys";
import type { WithBaseUnits } from "@/domain/units";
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
          status: filters?.status,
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
    prefetchCursorList(client, salesOrdersKeys.list(organizationId, filters), (cursor, limit) =>
      loadSalesOrdersPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One order; another organization's order is "not found" here (rule F5). */
export async function loadSalesOrderDetail(
  organizationId: string,
  id: string,
): Promise<WithBaseUnits<SalesOrderDetail>> {
  const view = await unwrap(
    serverApi.GET("/api/v1/sales-orders/{id}", {
      params: { path: { id } },
    }),
  );
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, { code: "SALES.SALES_ORDER_NOT_FOUND", message: "Sales order not found" });
  }
  const baseUnits = await loadBaseUnitCodes(view.lines.map((line) => line.productId));
  return { ...toSalesOrderDetail(view), baseUnits };
}

export type DueDelivery = components["schemas"]["DueDeliveryResponse"];

export async function loadDueDeliveries(organizationId: string, date: string): Promise<DueDelivery[]> {
  return unwrap(
    serverApi.GET("/api/v1/recurring-order-templates/due", {
      params: { query: { organizationId, date } },
    }),
  );
}

/** What the new-order form offers: active customers and products read whole, every branch and warehouse. */
export async function loadSalesOrderReferences(organizationId: string) {
  const [customers, branches, warehouses, products] = await Promise.all([
    loadCustomerOptions(organizationId),
    loadBranches(organizationId),
    loadWarehouses(organizationId),
    loadProductOptions(organizationId),
  ]);
  return { customers, branches, warehouses, products };
}
