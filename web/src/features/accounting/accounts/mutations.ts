import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { accountsKeys } from "./keys";
import type { AccountFormValues } from "./schemas";

export function useCreateAccount(organizationId: string) {
  return useApiMutation({
    call: (values: AccountFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/accounts", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: {
            organizationId,
            code: normalizeCode(values.code),
            name: values.name.trim(),
            accountType: values.accountType,
            normalBalance: values.normalBalance,
            parentId: values.parentId || undefined,
            postable: values.postable,
            role: values.role || undefined,
          },
        }),
      ),
    invalidates: () => [accountsKeys.all(organizationId)],
    refresh: true,
  });
}

export function useUpdateAccount(organizationId: string, account: { id: string; version: number }) {
  return useApiMutation({
    call: (values: AccountFormValues) =>
      unwrap(
        api.PUT("/api/v1/accounts/{id}", {
          params: { path: { id: account.id }, header: { "If-Match": ifMatch(account.version) } },
          body: {
            name: values.name.trim(),
            parentId: values.parentId || undefined,
            postable: values.postable,
            role: values.role || undefined,
          },
        }),
      ),
    invalidates: () => [accountsKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetAccountStatus(organizationId: string, accountId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/accounts/{id}/archive", { params: { path: { id: accountId } } })
          : api.POST("/api/v1/accounts/{id}/activate", { params: { path: { id: accountId } } }),
      ),
    invalidates: () => [accountsKeys.all(organizationId)],
    refresh: true,
  });
}
