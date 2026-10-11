import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { salesOrdersKeys } from "../orders/keys";
import { templatesKeys } from "./keys";
import { toCreateTemplateRequest, toUpdateTemplateRequest, type TemplateFormValues } from "./schemas";

/** Give a customer a standing order. One Idempotency-Key per open form. */
export function useCreateTemplate(
  organizationId: string,
  customerId: string,
  uomOf: (productId: string) => string,
) {
  return useApiMutation({
    call: (values: TemplateFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/recurring-order-templates", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toCreateTemplateRequest(values, customerId, organizationId, uomOf),
        }),
      ),
    invalidates: () => [templatesKeys.all(organizationId)],
    refresh: true,
  });
}

/** Change the schedule: a master-data `PUT` with the version shown (`If-Match`). */
export function useUpdateTemplate(
  organizationId: string,
  template: { id: string; version: number },
  uomOf: (productId: string) => string,
) {
  return useApiMutation({
    call: (values: TemplateFormValues) =>
      unwrap(
        api.PUT("/api/v1/recurring-order-templates/{id}", {
          params: { path: { id: template.id }, header: { "If-Match": ifMatch(template.version) } },
          body: toUpdateTemplateRequest(values, uomOf),
        }),
      ),
    invalidates: () => [templatesKeys.all(organizationId)],
    refresh: true,
  });
}

export type TemplateCommand = "pause" | "resume" | "archive";

const COMMAND_PATHS = {
  pause: "/api/v1/recurring-order-templates/{id}/pause",
  resume: "/api/v1/recurring-order-templates/{id}/resume",
  archive: "/api/v1/recurring-order-templates/{id}/archive",
} as const;

/** Pause, resume or archive a standing order. */
export function useTemplateCommand(organizationId: string, id: string) {
  return useApiMutation({
    call: (command: TemplateCommand) =>
      unwrap(api.POST(COMMAND_PATHS[command], { params: { path: { id } } })),
    invalidates: () => [templatesKeys.all(organizationId)],
    refresh: true,
  });
}

/** Prepare the draft orders of the chosen standing orders for a date. Idempotent: one key per press. */
export function usePrepareDrafts(organizationId: string) {
  return useApiMutation({
    call: (input: { date: string; templateIds: string[] }, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/recurring-order-templates/due/drafts", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: input,
        }),
      ),
    invalidates: (_data, { date }) => [
      templatesKeys.due(organizationId, date),
      salesOrdersKeys.all(organizationId),
    ],
    refresh: true,
  });
}
