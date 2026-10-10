import "server-only";
import { loadBranches } from "@/features/organization/server";
import { loadSupplierOptions } from "@/features/supplier/server";
import type { DehydratedState } from "@tanstack/react-query";
import { serverApi, unwrap } from "@/data/api/server";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { paymentsKeys } from "./keys";
import {
  toSupplierPaymentDetail,
  toSupplierPaymentRow,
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

export async function loadSupplierPaymentDetail(id: string): Promise<SupplierPaymentDetail> {
  const view = await unwrap(
    serverApi.GET("/api/v1/supplier-payments/{id}", {
      params: { path: { id } },
    }),
  );
  return toSupplierPaymentDetail(view);
}

/** What the new-document form offers: every branch/supplier (and warehouse/product), read whole. */
export async function loadPaymentReferences(organizationId: string) {
  const [branches, suppliers] = await Promise.all([
    loadBranches(organizationId),
    loadSupplierOptions(organizationId),
  ]);
  return { branches, suppliers };
}
