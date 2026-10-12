import { api, unwrap } from "@/data/api/browser";
import { useApiMutation } from "@/data/query/mutation";
import { organizationsKeys } from "./keys";
import { toCreateOrganizationRequest, type OrganizationFormValues } from "./schemas";

/** Create a company (super administrators only). One Idempotency-Key per open form: a retry does not make a second chart of accounts. */
export function useCreateOrganization() {
  return useApiMutation({
    call: (values: OrganizationFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/organizations", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toCreateOrganizationRequest(values),
        }),
      ),
    invalidates: () => [organizationsKeys.all()],
    // The company switcher in the shell reads the same list.
    refresh: true,
  });
}

export function useSetOrganizationStatus(organizationId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/organizations/{id}/archive", { params: { path: { id: organizationId } } })
          : api.POST("/api/v1/organizations/{id}/activate", { params: { path: { id: organizationId } } }),
      ),
    invalidates: () => [organizationsKeys.all()],
    refresh: true,
  });
}
