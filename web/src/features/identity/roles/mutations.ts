import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { rolesKeys } from "./keys";
import {
  toAssignRoleRequest,
  toSaveRoleRequest,
  type AssignRoleFormValues,
  type RoleFormValues,
} from "./schemas";

export function useCreateRole(organizationId: string) {
  return useApiMutation({
    call: (values: RoleFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/roles", {
          params: {
            query: { organizationId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toSaveRoleRequest(values),
        }),
      ),
    invalidates: () => [rolesKeys.all(organizationId)],
  });
}

export function useUpdateRole(organizationId: string, role: { id: string; version: number }) {
  return useApiMutation({
    call: (values: RoleFormValues) =>
      unwrap(
        api.PUT("/api/v1/roles/{id}", {
          params: {
            path: { id: role.id },
            query: { organizationId },
            header: { "If-Match": ifMatch(role.version) },
          },
          body: toSaveRoleRequest(values),
        }),
      ),
    invalidates: () => [rolesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useArchiveRole(organizationId: string, roleId: string) {
  return useApiMutation({
    call: () =>
      unwrap(
        api.POST("/api/v1/roles/{id}/archive", {
          params: { path: { id: roleId }, query: { organizationId } },
        }),
      ),
    invalidates: () => [rolesKeys.all(organizationId)],
    refresh: true,
  });
}

export function useAssignRole(organizationId: string, accountId: string) {
  return useApiMutation({
    call: (values: AssignRoleFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/users/{accountId}/roles", {
          params: {
            path: { accountId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toAssignRoleRequest(values),
        }),
      ),
    invalidates: () => [rolesKeys.assignments(organizationId, accountId)],
    refresh: true,
  });
}

export function useRevokeRoleAssignment(organizationId: string, accountId: string) {
  return useApiMutation({
    call: (assignmentId: string) =>
      unwrap(
        api.DELETE("/api/v1/users/{accountId}/roles/{assignmentId}", {
          params: { path: { accountId, assignmentId } },
        }),
      ),
    invalidates: () => [rolesKeys.assignments(organizationId, accountId)],
    refresh: true,
  });
}
