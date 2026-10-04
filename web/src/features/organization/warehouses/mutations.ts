import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { warehousesKeys } from "./keys";
import type { WarehouseFormValues } from "./schemas";

export function useCreateWarehouse(organizationId: string) {
  return useApiMutation({
    call: (values: WarehouseFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/warehouses", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: {
            organizationId,
            code: normalizeCode(values.code),
            name: values.name.trim(),
            type: values.type,
            allowNegativeStock: values.allowNegativeStock,
          },
        }),
      ),
    invalidates: () => [warehousesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useUpdateWarehouse(organizationId: string, warehouse: { id: string; version: number }) {
  return useApiMutation({
    call: (values: WarehouseFormValues) =>
      unwrap(
        api.PUT("/api/v1/warehouses/{id}", {
          params: { path: { id: warehouse.id }, header: { "If-Match": ifMatch(warehouse.version) } },
          body: {
            name: values.name.trim(),
            type: values.type,
            allowNegativeStock: values.allowNegativeStock,
          },
        }),
      ),
    invalidates: () => [warehousesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetWarehouseStatus(organizationId: string, warehouseId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/warehouses/{id}/archive", { params: { path: { id: warehouseId } } })
          : api.POST("/api/v1/warehouses/{id}/activate", { params: { path: { id: warehouseId } } }),
      ),
    invalidates: () => [warehousesKeys.all(organizationId)],
    refresh: true,
  });
}
