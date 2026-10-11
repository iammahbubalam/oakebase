import "server-only";
import { paymentStatusQuery, type PaymentStatusFilter } from "@/domain/payment-status";
import { loadBaseUnitCodes, loadProductOptions, loadUnitOptions } from "@/features/catalog/server";
import type { WithBaseUnits } from "@/domain/units";
import { loadBranches, loadWarehouses } from "@/features/organization/server";
import { loadSupplierOptions } from "@/features/supplier/server";
import type { DehydratedState } from "@tanstack/react-query";
import { ApiError } from "@/data/api/errors";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { directPurchasesKeys } from "./keys";
import {
  toDirectPurchaseDetail,
  toDirectPurchaseRow,
  type DirectPurchaseDetail,
  type DirectPurchaseRow,
} from "./mappers";

async function loadDirectPurchasesPage(
  organizationId: string,
  filters:
    | {
        supplierId?: string;
        warehouseId?: string;
        from?: string;
        to?: string;
        paymentStatus?: PaymentStatusFilter;
      }
    | undefined,
  cursor: string | undefined,
  limit: number,
): Promise<CursorPage<DirectPurchaseRow>> {
  const page = await unwrap(
    serverApi.GET("/api/v1/direct-purchases", {
      params: {
        query: {
          organizationId,
          supplierId: filters?.supplierId,
          warehouseId: filters?.warehouseId,
          from: filters?.from,
          to: filters?.to,
          paymentStatus: paymentStatusQuery(filters?.paymentStatus),
          cursor,
          limit,
        },
      },
    }),
  );
  return { items: page.items.map(toDirectPurchaseRow), nextCursor: page.nextCursor };
}

export async function loadDirectPurchasesScreen(
  organizationId: string,
  filters?: {
    supplierId?: string;
    warehouseId?: string;
    from?: string;
    to?: string;
    paymentStatus?: PaymentStatusFilter;
  },
): Promise<DehydratedState> {
  return prefetched((client) =>
    prefetchCursorList(client, directPurchasesKeys.list(organizationId, filters), (cursor, limit) =>
      loadDirectPurchasesPage(organizationId, filters, cursor, limit),
    ),
  );
}

/** One document; another organization's reads as not found here (rule F5). */
export async function loadDirectPurchaseDetail(
  organizationId: string,
  id: string,
): Promise<WithBaseUnits<DirectPurchaseDetail>> {
  const view = await unwrap(
    serverApi.GET("/api/v1/direct-purchases/{id}", {
      params: { path: { id } },
    }),
  );
  if (view.organizationId !== organizationId) {
    throw new ApiError(404, {
      code: "PURCHASING.DIRECT_PURCHASE_NOT_FOUND",
      message: "Direct purchase not found",
    });
  }
  const baseUnits = await loadBaseUnitCodes(view.lines.map((line) => line.productId));
  return { ...toDirectPurchaseDetail(view), baseUnits };
}

/** What the new-document form offers: every branch/supplier (and warehouse/product), read whole. */
export async function loadDirectPurchaseReferences(organizationId: string) {
  const [branches, warehouses, suppliers, products, units] = await Promise.all([
    loadBranches(organizationId),
    loadWarehouses(organizationId),
    loadSupplierOptions(organizationId),
    loadProductOptions(organizationId),
    loadUnitOptions(),
  ]);
  return { branches, warehouses, suppliers, products, units };
}
