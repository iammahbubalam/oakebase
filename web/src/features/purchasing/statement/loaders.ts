import "server-only";
import { serverApi, unwrap } from "@/data/api/server";
import { toSupplierStatementRow, type SupplierStatementRow } from "./mappers";
import type { StatementFilters } from "./schemas";

export async function loadSupplierStatement(
  organizationId: string,
  supplierId: string,
  filters?: StatementFilters,
): Promise<SupplierStatementRow[]> {
  const lines = await unwrap(
    serverApi.GET("/api/v1/suppliers/{supplierId}/statement", {
      params: {
        path: { supplierId },
        query: {
          organizationId,
          from: filters?.from || undefined,
          to: filters?.to || undefined,
        },
      },
    }),
  );
  return lines.map(toSupplierStatementRow);
}
