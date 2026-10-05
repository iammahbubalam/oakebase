import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { suppliersKeys } from "./keys";
import {
  toSupplierAddressRequest,
  toSupplierContactRequest,
  toSupplierCreateRequest,
  toSupplierUpdateRequest,
  type SupplierAddressFormValues,
  type SupplierContactFormValues,
  type SupplierFormValues,
} from "./schemas";

export function useCreateSupplier(organizationId: string) {
  return useApiMutation({
    call: (values: SupplierFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/suppliers", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: toSupplierCreateRequest(values, organizationId),
        }),
      ),
    invalidates: () => [suppliersKeys.all(organizationId)],
  });
}

export function useUpdateSupplier(organizationId: string, supplier: { id: string; version: number }) {
  return useApiMutation({
    call: (values: SupplierFormValues) =>
      unwrap(
        api.PUT("/api/v1/suppliers/{id}", {
          params: { path: { id: supplier.id }, header: { "If-Match": ifMatch(supplier.version) } },
          body: toSupplierUpdateRequest(values),
        }),
      ),
    invalidates: () => [suppliersKeys.all(organizationId)],
    refresh: true,
  });
}

export function useSetSupplierStatus(organizationId: string, supplierId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/suppliers/{id}/archive", { params: { path: { id: supplierId } } })
          : api.POST("/api/v1/suppliers/{id}/activate", { params: { path: { id: supplierId } } }),
      ),
    invalidates: () => [suppliersKeys.all(organizationId)],
    refresh: true,
  });
}

export function useCreateSupplierAddress(organizationId: string, supplierId: string) {
  return useApiMutation({
    call: (values: SupplierAddressFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/suppliers/{supplierId}/addresses", {
          params: {
            path: { supplierId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toSupplierAddressRequest(values),
        }),
      ),
    invalidates: () => [
      suppliersKeys.addresses(organizationId, supplierId),
      suppliersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useUpdateSupplierAddress(
  organizationId: string,
  supplierId: string,
  address: { id: string; version: number },
) {
  return useApiMutation({
    call: (values: SupplierAddressFormValues) =>
      unwrap(
        api.PUT("/api/v1/suppliers/{supplierId}/addresses/{addressId}", {
          params: {
            path: { supplierId, addressId: address.id },
            header: { "If-Match": ifMatch(address.version) },
          },
          body: toSupplierAddressRequest(values),
        }),
      ),
    invalidates: () => [
      suppliersKeys.addresses(organizationId, supplierId),
      suppliersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useDeleteSupplierAddress(organizationId: string, supplierId: string) {
  return useApiMutation({
    call: (addressId: string) =>
      unwrap(
        api.DELETE("/api/v1/suppliers/{supplierId}/addresses/{addressId}", {
          params: { path: { supplierId, addressId } },
        }),
      ),
    invalidates: () => [
      suppliersKeys.addresses(organizationId, supplierId),
      suppliersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useCreateSupplierContact(organizationId: string, supplierId: string) {
  return useApiMutation({
    call: (values: SupplierContactFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/suppliers/{supplierId}/contacts", {
          params: {
            path: { supplierId },
            header: { "Idempotency-Key": idempotencyKey },
          },
          body: toSupplierContactRequest(values),
        }),
      ),
    invalidates: () => [
      suppliersKeys.contacts(organizationId, supplierId),
      suppliersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useUpdateSupplierContact(
  organizationId: string,
  supplierId: string,
  contact: { id: string; version: number },
) {
  return useApiMutation({
    call: (values: SupplierContactFormValues) =>
      unwrap(
        api.PUT("/api/v1/suppliers/{supplierId}/contacts/{contactId}", {
          params: {
            path: { supplierId, contactId: contact.id },
            header: { "If-Match": ifMatch(contact.version) },
          },
          body: toSupplierContactRequest(values),
        }),
      ),
    invalidates: () => [
      suppliersKeys.contacts(organizationId, supplierId),
      suppliersKeys.all(organizationId),
    ],
    refresh: true,
  });
}

export function useDeleteSupplierContact(organizationId: string, supplierId: string) {
  return useApiMutation({
    call: (contactId: string) =>
      unwrap(
        api.DELETE("/api/v1/suppliers/{supplierId}/contacts/{contactId}", {
          params: { path: { supplierId, contactId } },
        }),
      ),
    invalidates: () => [
      suppliersKeys.contacts(organizationId, supplierId),
      suppliersKeys.all(organizationId),
    ],
    refresh: true,
  });
}
