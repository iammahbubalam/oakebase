import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { categoriesKeys } from "./keys";
import type { CategoryFormValues } from "./schemas";

const text = (v: string) => v.trim() || undefined;

/** Create — one Idempotency-Key per open dialog, so a retried *Save* replays. */
export function useCreateCategory(organizationId: string) {
  return useApiMutation({
    call: (values: CategoryFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/categories", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: {
            organizationId,
            code: normalizeCode(values.code),
            name: values.name.trim(),
            description: text(values.description),
          },
        }),
      ),
    invalidates: () => [categoriesKeys.all(organizationId)],
  });
}

/** Rename / re-describe — `If-Match` with the version the user saw (412 if it changed meanwhile). */
export function useUpdateCategory(organizationId: string, category: { id: string; version: number }) {
  return useApiMutation({
    call: (values: CategoryFormValues) =>
      unwrap(
        api.PUT("/api/v1/categories/{id}", {
          params: { path: { id: category.id }, header: { "If-Match": ifMatch(category.version) } },
          body: { name: values.name.trim(), description: text(values.description) },
        }),
      ),
    invalidates: () => [categoriesKeys.all(organizationId)],
  });
}

export function useSetCategoryStatus(organizationId: string, categoryId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/categories/{id}/archive", { params: { path: { id: categoryId } } })
          : api.POST("/api/v1/categories/{id}/activate", { params: { path: { id: categoryId } } }),
      ),
    invalidates: () => [categoriesKeys.all(organizationId)],
  });
}
