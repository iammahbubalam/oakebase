import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { usersKeys } from "./keys";
import {
  toChangePasswordRequest,
  toCreateUserRequest,
  type ChangePasswordFormValues,
  type CreateUserFormValues,
} from "./schemas";

export function useCreateUser(organizationId: string) {
  return useApiMutation({
    call: (values: CreateUserFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/users", {
          params: { query: { organizationId }, header: { "Idempotency-Key": idempotencyKey } },
          body: toCreateUserRequest(values),
        }),
      ),
    invalidates: () => [usersKeys.all(organizationId)],
  });
}

export function useChangeUserPassword(organizationId: string, userId: string) {
  return useApiMutation({
    call: (values: ChangePasswordFormValues) =>
      unwrap(
        api.POST("/api/v1/users/{id}/password", {
          params: { path: { id: userId }, query: { organizationId } },
          body: toChangePasswordRequest(values),
        }),
      ),
    invalidates: () => [usersKeys.all(organizationId)],
  });
}

export function useSetUserStatus(organizationId: string, userId: string) {
  return useApiMutation({
    call: (to: "enable" | "disable") =>
      unwrap(
        to === "enable"
          ? api.POST("/api/v1/users/{id}/enable", {
              params: { path: { id: userId }, query: { organizationId } },
            })
          : api.POST("/api/v1/users/{id}/disable", {
              params: { path: { id: userId }, query: { organizationId } },
            }),
      ),
    invalidates: () => [usersKeys.all(organizationId)],
    refresh: true,
  });
}

export function useRevokeUserSessions(organizationId: string, accountId: string) {
  return useApiMutation({
    call: () =>
      unwrap(
        api.POST("/api/v1/users/{accountId}/revoke-sessions", {
          params: { path: { accountId }, query: { organizationId } },
        }),
      ),
    invalidates: () => [usersKeys.all(organizationId)],
  });
}
