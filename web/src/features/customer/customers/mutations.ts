import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { toPointRequest } from "@/lib/geo/point-draft";
import { customersKeys } from "./keys";
import {
  toCreateCustomerAddressRequest,
  toCustomerAddressRequest,
  toCustomerContactRequest,
  toCustomerInteractionRequest,
  toCustomerRequest,
  type AddressPointFormValues,
  type CustomerAddressFormValues,
  type CustomerContactFormValues,
  type CustomerInteractionFormValues,
  type CustomerFormValues,
} from "./schemas";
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

export function useCreateCustomerAddress(organizationId: string, customerId: string) {
  return useApiMutation({
    call: (values: CustomerAddressFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/customers/{customerId}/addresses", {
          params: {
            path: { customerId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toCreateCustomerAddressRequest(values),
        }),
      ),
    invalidates: () => [
      customersKeys.addresses(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

/** Set (or correct) the place of a saved address: its own command with its own `If-Match`, never part of an address text save. */
export function useSetAddressPoint(
  organizationId: string,
  customerId: string,
  address: { id: string; version: number },
) {
  return useApiMutation({
    call: (values: AddressPointFormValues) =>
      unwrap(
        api.PUT("/api/v1/customers/{customerId}/addresses/{addressId}/point", {
          params: {
            path: { customerId, addressId: address.id },
            header: { "If-Match": ifMatch(address.version) },
          },
          body: toPointRequest(values.point)!,
        }),
      ),
    invalidates: () => [
      customersKeys.addresses(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

/** Take the place off a saved address (answers 200 with the address; clearing where there is none changes nothing). */
export function useClearAddressPoint(
  organizationId: string,
  customerId: string,
  address: { id: string; version: number },
) {
  return useApiMutation({
    call: () =>
      unwrap(
        api.DELETE("/api/v1/customers/{customerId}/addresses/{addressId}/point", {
          params: {
            path: { customerId, addressId: address.id },
            header: { "If-Match": ifMatch(address.version) },
          },
        }),
      ),
    invalidates: () => [
      customersKeys.addresses(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useUpdateCustomerAddress(
  organizationId: string,
  customerId: string,
  address: { id: string; version: number },
) {
  return useApiMutation({
    call: (values: CustomerAddressFormValues) =>
      unwrap(
        api.PUT("/api/v1/customers/{customerId}/addresses/{addressId}", {
          params: {
            path: { customerId, addressId: address.id },
            header: { "If-Match": ifMatch(address.version) },
          },
          body: toCustomerAddressRequest(values),
        }),
      ),
    invalidates: () => [
      customersKeys.addresses(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useDeleteCustomerAddress(organizationId: string, customerId: string) {
  return useApiMutation({
    call: (addressId: string) =>
      unwrap(
        api.DELETE("/api/v1/customers/{customerId}/addresses/{addressId}", {
          params: { path: { customerId, addressId } },
        }),
      ),
    invalidates: () => [
      customersKeys.addresses(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useCreateCustomerContact(organizationId: string, customerId: string) {
  return useApiMutation({
    call: (values: CustomerContactFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/customers/{customerId}/contacts", {
          params: {
            path: { customerId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toCustomerContactRequest(values),
        }),
      ),
    invalidates: () => [
      customersKeys.contacts(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useUpdateCustomerContact(
  organizationId: string,
  customerId: string,
  contact: { id: string; version: number },
) {
  return useApiMutation({
    call: (values: CustomerContactFormValues) =>
      unwrap(
        api.PUT("/api/v1/customers/{customerId}/contacts/{contactId}", {
          params: {
            path: { customerId, contactId: contact.id },
            header: { "If-Match": ifMatch(contact.version) },
          },
          body: toCustomerContactRequest(values),
        }),
      ),
    invalidates: () => [
      customersKeys.contacts(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useDeleteCustomerContact(organizationId: string, customerId: string) {
  return useApiMutation({
    call: (contactId: string) =>
      unwrap(
        api.DELETE("/api/v1/customers/{customerId}/contacts/{contactId}", {
          params: { path: { customerId, contactId } },
        }),
      ),
    invalidates: () => [
      customersKeys.contacts(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useCreateCustomerInteraction(
  organizationId: string,
  customerId: string,
  timeZone: string | null = null,
) {
  return useApiMutation({
    call: (values: CustomerInteractionFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/customers/{customerId}/interactions", {
          params: {
            path: { customerId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toCustomerInteractionRequest(values, timeZone),
        }),
      ),
    invalidates: () => [
      customersKeys.interactions(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useUpdateCustomerInteraction(
  organizationId: string,
  customerId: string,
  interaction: { id: string; version: number },
  timeZone: string | null = null,
) {
  return useApiMutation({
    call: (values: CustomerInteractionFormValues) =>
      unwrap(
        api.PUT("/api/v1/customers/{customerId}/interactions/{interactionId}", {
          params: {
            path: { customerId, interactionId: interaction.id },
            header: { "If-Match": ifMatch(interaction.version) },
          },
          body: toCustomerInteractionRequest(values, timeZone),
        }),
      ),
    invalidates: () => [
      customersKeys.interactions(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useDeleteCustomerInteraction(organizationId: string, customerId: string) {
  return useApiMutation({
    call: (interactionId: string) =>
      unwrap(
        api.DELETE("/api/v1/customers/{customerId}/interactions/{interactionId}", {
          params: { path: { customerId, interactionId } },
        }),
      ),
    invalidates: () => [
      customersKeys.interactions(organizationId, customerId),
      customersKeys.all(organizationId),
    ],
    refresh: true,
  });
}
