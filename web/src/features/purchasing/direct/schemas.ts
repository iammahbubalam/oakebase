import { PAYMENT_STATUSES } from "@/domain/payment-status";
import * as z from "zod/mini";
import { dateParam, idParam, searchParam } from "@/lib/url/filter-fields";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import { dateErrorFields } from "@/data/forms/date-errors";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import {
  MONEY_SCALE,
  QUANTITY_SCALE,
  compareDecimals,
  formatDecimal,
  lineTotal,
  parseDecimal,
  sumDecimals,
} from "@/domain/decimal";
import type { components } from "@/generated/schema";

/** The URL parameters of this list (rule D4). A malformed value reads as "not set", never as an error page. */
export const DIRECT_PURCHASE_FILTERS = {
  q: searchParam(),
  supplierId: idParam(),
  locationId: idParam(),
  orgUnitId: idParam(),
  from: dateParam(),
  to: dateParam(),
  paymentStatus: z.optional(z.enum(PAYMENT_STATUSES)),
};

type RecordDirectPurchaseRequest = components["schemas"]["RecordDirectPurchaseRequest"];

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const COST = /^[0-9]+(\.[0-9]{1,4})?$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;

const optionalDate = (message: string) =>
  z.optional(z.string().check(z.refine((v) => v.trim() === "" || DATE.test(v.trim()), message)));

/** One product line as typed (every input is text). The unit is the product's base unit. */
export const directPurchaseLineSchema = z.object({
  productId: z.string().check(z.minLength(1, "Choose a product.")),
  /** The unit when it is not the product's base unit (a case, a box); "" means the base unit. */
  uomId: z.string(),
  quantity: z
    .string()
    .check(
      z.refine(
        (v) => QUANTITY.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0,
        "Enter a quantity above 0 (up to 6 decimals).",
      ),
    ),
  unitCost: z
    .string()
    .check(z.refine((v) => COST.test(v.trim()), "Enter the cost per unit (up to 4 decimals).")),
  batchNo: optionalText(60),
  manufacturedOn: optionalDate("Enter a date."),
  expiresOn: optionalDate("Enter a date."),
});

export type DirectPurchaseLineValues = z.infer<typeof directPurchaseLineSchema>;

export const directPurchaseFormSchema = z.object({
  locationId: z.string().check(z.minLength(1, "Choose the place the goods arrive in.")),
  supplierId: z.string().check(z.minLength(1, "Choose the supplier.")),
  occurredAt: requiredText(50, "Enter the purchase date and time."),
  memo: optionalText(500),
  lines: z.array(directPurchaseLineSchema).check(z.minLength(1, "Add at least one product.")),
});

export type DirectPurchaseFormValues = z.infer<typeof directPurchaseFormSchema>;

export const DIRECT_PURCHASE_FORM_FIELDS = [
  "locationId",
  "supplierId",
  "occurredAt",
  "memo",
  "lines",
] as const;

export const DIRECT_PURCHASE_ERROR_FIELDS: Record<string, FieldErrorRule<DirectPurchaseFormValues>> = {
  ...dateErrorFields<DirectPurchaseFormValues>("occurredAt"),
  "PURCHASING.SUPPLIER_INACTIVE": {
    field: "supplierId",
    message: "This supplier is archived or no longer exists. Choose another.",
  },
  "PURCHASING.LOCATION_INACTIVE": {
    field: "locationId",
    message: "This place is archived or no longer exists. Choose another.",
  },
  "PURCHASING.LOCATION_CANNOT_RECEIVE": {
    field: "locationId",
    message: "This place is not set up to receive goods. Choose another, or switch receiving on for it.",
  },
  "PURCHASING.LOCATION_NOT_FOUND": {
    field: "locationId",
    message: "This place was not found, or is not available to you. Choose another.",
  },
  "PURCHASING.PRODUCT_INACTIVE": {
    field: "lines",
    message: "One of the products is archived or no longer exists. Remove it and try again.",
  },
  "INVENTORY.BATCH_REQUIRED": {
    field: "lines",
    message: "A batch-tracked product needs a batch number.",
  },
};

export const EMPTY_DIRECT_LINE: DirectPurchaseLineValues = {
  productId: "",
  uomId: "",
  quantity: "",
  unitCost: "",
  batchNo: "",
  manufacturedOn: "",
  expiresOn: "",
};

/** The form's starting values: the only place is chosen for the user, several are left to choose. */
export function directPurchaseFormDefaults(
  defaults: { locationId?: string; supplierId?: string },
  timeZone: string | null,
): DirectPurchaseFormValues {
  return {
    locationId: defaults.locationId ?? "",
    supplierId: defaults.supplierId ?? "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: [{ ...EMPTY_DIRECT_LINE }],
  };
}

/** What one line is worth, exact; `null` while quantity or cost is not a valid number yet. */
export function directPurchaseLineAmount(
  line: Pick<DirectPurchaseLineValues, "quantity" | "unitCost">,
): string | null {
  if (!QUANTITY.test(line.quantity.trim()) || !COST.test(line.unitCost.trim())) return null;
  return lineTotal(line.quantity.trim(), line.unitCost.trim());
}

/** The purchase's total over the lines that have a valid amount so far. */
export function directPurchaseFormTotal(lines: readonly DirectPurchaseLineValues[]): string {
  return sumDecimals(
    lines.flatMap((line) => directPurchaseLineAmount(line) ?? []),
    MONEY_SCALE,
  );
}

/**
 * The request body. Each line's unit is its product's base unit (`uomOf`); batch details go only for batch-tracked
 * products (`isBatchTracked`), so a number typed and then abandoned by changing the product is never sent.
 */
export function toRecordDirectPurchaseRequest(
  values: DirectPurchaseFormValues,
  organizationId: string,
  timeZone: string | null,
  products: { uomOf: (productId: string) => string; isBatchTracked: (productId: string) => boolean },
): EveryField<RecordDirectPurchaseRequest> {
  return {
    organizationId,
    locationId: values.locationId,
    supplierId: values.supplierId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    lines: values.lines.map((line) => {
      const tracked = products.isBatchTracked(line.productId);
      return {
        productId: line.productId,
        uomId: line.uomId || products.uomOf(line.productId),
        quantity: formatDecimal(parseDecimal(line.quantity, QUANTITY_SCALE), QUANTITY_SCALE),
        unitCost: formatDecimal(parseDecimal(line.unitCost, MONEY_SCALE), MONEY_SCALE),
        batchNo: tracked ? line.batchNo?.trim() || undefined : undefined,
        manufacturedOn: tracked ? line.manufacturedOn?.trim() || undefined : undefined,
        expiresOn: tracked ? line.expiresOn?.trim() || undefined : undefined,
      };
    }),
  };
}
