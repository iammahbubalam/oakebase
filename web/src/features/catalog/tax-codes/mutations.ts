import { api, unwrap } from "@/data/api/browser";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { normalizeCode } from "@/domain/code";
import { taxCodesKeys } from "./keys";
import type { TaxCodeRow } from "./mappers";
import type { TaxCodeFormValues } from "./schemas";

export function useCreateTaxCode(organizationId: string) {
  return useApiMutation({
    call: (values: TaxCodeFormValues, { idempotencyKey }) =>
      unwrap(
        api.POST("/api/v1/tax-codes", {
          params: { header: { "Idempotency-Key": idempotencyKey } },
          body: {
            organizationId,
            code: normalizeCode(values.code),
            name: values.name.trim(),
            rate: values.rate.trim(),
            priceInclusive: values.priceInclusive,
          },
        }),
      ),
    invalidates: () => [taxCodesKeys.all()],
  });
}

/** Edit name, rate and inclusivity; the ledger accounts are carried over unchanged (the PUT replaces all). */
export function useUpdateTaxCode(organizationId: string, taxCode: TaxCodeRow) {
  return useApiMutation({
    call: (values: TaxCodeFormValues) =>
      unwrap(
        api.PUT("/api/v1/tax-codes/{id}", {
          params: { path: { id: taxCode.id }, header: { "If-Match": ifMatch(taxCode.version) } },
          body: {
            organizationId,
            name: values.name.trim(),
            rate: values.rate.trim(),
            priceInclusive: values.priceInclusive,
            inputAccountId: taxCode.inputAccountId ?? undefined,
            outputAccountId: taxCode.outputAccountId ?? undefined,
          },
        }),
      ),
    invalidates: () => [taxCodesKeys.all()],
  });
}
