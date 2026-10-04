import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { branchesKeys } from "./keys";
import { toBranchRequest, type BranchFormValues } from "./schemas";

export function useCreateBranch(organizationId: string) {
  return useApiMutation({
    call: (values: BranchFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/branches", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: { organizationId, code: normalizeCode(values.code), ...toBranchRequest(values) },
        }),
      ),
    invalidates: () => [branchesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useUpdateBranch(
  organizationId: string,
  branch: { id: string; version: number; country: string | null },
) {
  return useApiMutation({
    call: (values: BranchFormValues) =>
      unwrap(
        api.PUT("/api/v1/branches/{id}", {
          params: { path: { id: branch.id }, header: { "If-Match": ifMatch(branch.version) } },
          body: toBranchRequest(values, branch.country),
        }),
      ),
    invalidates: () => [branchesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetBranchStatus(organizationId: string, branchId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/branches/{id}/archive", { params: { path: { id: branchId } } })
          : api.POST("/api/v1/branches/{id}/activate", { params: { path: { id: branchId } } }),
      ),
    invalidates: () => [branchesKeys.all(organizationId)],
    refresh: true,
  });
}
