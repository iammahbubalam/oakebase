import * as z from "zod/mini";
import type { EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import { MONEY_SCALE, compareDecimals, formatDecimal, parseDecimal } from "@/domain/decimal";
import type { components } from "@/generated/schema";

type SetCustomerPriceRequest = components["schemas"]["SetCustomerPriceRequest"];

const PRICE = /^[0-9]+(\.[0-9]{1,4})?$/;

export const customerPriceFormSchema = z.object({
  productId: z.string().check(z.minLength(1, "Choose a product.")),
  unitPrice: z
    .string()
    .check(
      z.refine(
        (v) => PRICE.test(v.trim()) && compareDecimals(v.trim(), "0", MONEY_SCALE) > 0,
        "Enter a price above 0 (up to 4 decimals).",
      ),
    ),
  effectiveFrom: z.string().check(z.minLength(1, "Enter when the price starts.")),
});

export type CustomerPriceFormValues = z.infer<typeof customerPriceFormSchema>;

export const CUSTOMER_PRICE_FORM_FIELDS = ["productId", "unitPrice", "effectiveFrom"] as const;

export const CUSTOMER_PRICE_ERROR_FIELDS: Record<string, FieldErrorRule<CustomerPriceFormValues>> = {
  "SALES.CUSTOMER_PRICE_EXISTS": {
    field: "effectiveFrom",
    message:
      "This customer already has a price for this product from exactly that moment. Prices are never edited — start the corrected price a minute later.",
  },
};

export function customerPriceFormDefaults(timeZone: string | null): CustomerPriceFormValues {
  return { productId: "", unitPrice: "", effectiveFrom: nowLocalInput(timeZone) };
}

/** The request: the product's base unit, the price at the backend's scale, the start as an instant in the organization's zone. */
export function toSetCustomerPriceRequest(
  values: CustomerPriceFormValues,
  customerId: string,
  organizationId: string,
  timeZone: string | null,
  uomOf: (productId: string) => string,
): EveryField<SetCustomerPriceRequest> {
  return {
    organizationId,
    customerId,
    productId: values.productId,
    uomId: uomOf(values.productId),
    unitPrice: formatDecimal(parseDecimal(values.unitPrice, MONEY_SCALE), MONEY_SCALE),
    effectiveFrom: fromLocalInput(values.effectiveFrom, timeZone ?? "UTC"),
  };
}
