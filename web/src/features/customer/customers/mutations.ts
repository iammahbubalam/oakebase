import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { customersKeys } from "./keys";
import { toCustomerRequest, type CustomerFormValues } from "./schemas";
import type { StageCommand } from "./stage";

export function useCreateCustomer(organizationId: string) {
  return useApiMutation({
    call: (values: CustomerFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/customers", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: {
            ...toCustomerRequest(values),
            organizationId,
            code: normalizeCode(values.code),
            stage: values.stage,
          },
        }),
      ),
    invalidates: () => [customersKeys.all(organizationId)],
  });
}

/** Save an edit: every field, `If-Match` with the version shown (rule E2). */
export function useUpdateCustomer(
  organizationId: string,
  customer: { id: string; version: number; assignedTo: string | null },
) {
  return useApiMutation({
    call: (values: CustomerFormValues) =>
      unwrap(
        api.PUT("/api/v1/customers/{id}", {
          params: { path: { id: customer.id }, header: { "If-Match": ifMatch(customer.version) } },
          body: toCustomerRequest(values, customer),
        }),
      ),
    invalidates: () => [customersKeys.all(organizationId)],
    refresh: true,
  });
}

const STAGE_PATHS = {
  qualify: "/api/v1/customers/{id}/qualify",
  convert: "/api/v1/customers/{id}/convert",
  deactivate: "/api/v1/customers/{id}/deactivate",
  reactivate: "/api/v1/customers/{id}/reactivate",
} as const satisfies Record<StageCommand, string>;

/** A pipeline command — a command, not a field edit (rule A5). */
export function useCustomerStageCommand(organizationId: string, customerId: string) {
  return useApiMutation({
    call: (command: StageCommand) =>
      unwrap(api.POST(STAGE_PATHS[command], { params: { path: { id: customerId } } })),
    invalidates: () => [customersKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetCustomerStatus(organizationId: string, customerId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/customers/{id}/archive", { params: { path: { id: customerId } } })
          : api.POST("/api/v1/customers/{id}/activate", { params: { path: { id: customerId } } }),
      ),
    invalidates: () => [customersKeys.all(organizationId)],
    refresh: true,
  });
}
