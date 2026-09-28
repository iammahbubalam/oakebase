import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { productsKeys } from "./keys";
import type { ProductFormValues } from "./schemas";
import { toProductRequest } from "./schemas";

/**
 * Create a product. The Idempotency-Key is this form's intent (W-013): pressing *Save* again after
 * a lost answer replays the first result instead of answering "code already used".
 */
export function useCreateProduct(organizationId: string) {
  return useApiMutation({
    call: (values: ProductFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/products", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: { ...toProductRequest(values), organizationId, code: normalizeCode(values.code) },
        }),
      ),
    invalidates: () => [productsKeys.all(organizationId)],
  });
}

/**
 * Save an edit. `If-Match` carries the version the user saw: if someone saved in between, the
 * backend answers 412 and nothing is overwritten (rule E2). The whole product is sent (it is a PUT).
 */
export function useUpdateProduct(
  organizationId: string,
  product: {
    id: string;
    version: number;
    parentProductId: string | null;
    attributes: Record<string, unknown>;
  },
) {
  return useApiMutation({
    call: (values: ProductFormValues) =>
      unwrap(
        api.PUT("/api/v1/products/{id}", {
          params: { path: { id: product.id }, header: { "If-Match": ifMatch(product.version) } },
          body: toProductRequest(values, product),
        }),
      ),
    invalidates: () => [productsKeys.all(organizationId)],
    refresh: true,
  });
}

/** Archive or activate — commands, not field edits (rule A5); master data is never deleted (A7). */
export function useSetProductStatus(organizationId: string, productId: string) {
  return useApiMutation({
    call: (to: "archive" | "activate") =>
      unwrap(
        to === "archive"
          ? api.POST("/api/v1/products/{id}/archive", { params: { path: { id: productId } } })
          : api.POST("/api/v1/products/{id}/activate", { params: { path: { id: productId } } }),
      ),
    invalidates: () => [productsKeys.all(organizationId)],
    refresh: true,
  });
}

/** Add a unit conversion (1 from = factor to). One Idempotency-Key per open form. */
export function useAddConversion(productId: string) {
  return useApiMutation({
    call: (body: { fromUomId: string; toUomId: string; factor: string }, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/products/{productId}/conversions", {
          params: { path: { productId }, header: { "Idempotency-Key": idempotencyKey } },
          body,
        }),
      ),
    invalidates: () => [], // the conversions list is server-rendered: refreshed below
    refresh: true,
  });
}

/** Remove a conversion — a child row the backend deletes outright (there is no update). */
export function useDeleteConversion(productId: string) {
  return useApiMutation({
    call: (conversionId: string) =>
      unwrap(
        api.DELETE("/api/v1/products/{productId}/conversions/{conversionId}", {
          params: { path: { productId, conversionId } },
        }),
      ),
    invalidates: () => [],
    refresh: true,
  });
}

/**
 * Set the selling price. When a price exists its version goes as `If-Match`, so two people setting
 * the price at once cannot silently overwrite each other (412 for the second).
 */
export function useSetPrice(organizationId: string, productId: string, currentVersion: number | null) {
  return useApiMutation({
    call: (price: string) =>
      unwrap(
        api.PUT("/api/v1/products/{productId}/price", {
          params: {
            path: { productId },
            header: currentVersion === null ? {} : { "If-Match": ifMatch(currentVersion) },
          },
          body: { organizationId, price },
        }),
      ),
    invalidates: () => [],
    refresh: true,
  });
}
