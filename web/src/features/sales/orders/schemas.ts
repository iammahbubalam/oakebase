import * as z from "zod/mini";
import { idParam, searchParam } from "@/lib/url/filter-fields";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import { dateErrorFields } from "@/data/forms/date-errors";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, isCalendarDate, nowLocalInput } from "@/domain/datetime";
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

type CreateSalesOrderRequest = components["schemas"]["CreateSalesOrderRequest"];

export const SO_STATUSES = [
  "DRAFT",
  "CONFIRMED",
  "PARTIALLY_DELIVERED",
  "DELIVERED",
  "CLOSED",
  "CANCELLED",
] as const;

/** The URL parameters of the sales orders list (rule D4). A malformed value reads as "not set". */
export const SALES_ORDER_FILTERS = {
  q: searchParam(),
  customerId: idParam(),
  status: z.optional(z.enum(SO_STATUSES)),
  locationId: idParam(),
  orgUnitId: idParam(),
};

export type SalesOrderFilters = {
  status?: (typeof SO_STATUSES)[number];
  locationId?: string;
  orgUnitId?: string;
  q?: string;
  customerId?: string;
};

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const PRICE = /^[0-9]+(\.[0-9]{1,4})?$/;

/**
 * One product line as typed. A new line needs a price: the form pre-fills the customer's or the list price,
 * and when there is none the backend refuses the line (`SALES.PRICE_REQUIRED`), so the user types it here.
 */
export const salesOrderLineSchema = z.object({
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
  unitPrice: z
    .string()
    .check(
      z.refine(
        (v) => PRICE.test(v.trim()),
        "Enter the price per unit (up to 4 decimals). No price is set for this product.",
      ),
    ),
  /** Where the suggested price came from: "CUSTOMER", "CATALOG", "NONE" (asked, nothing found), "TYPED" (the user typed the price: never overwritten) or "" (not asked yet). Never sent. */
  priceSource: z.string(),
});

export type SalesOrderLineValues = z.infer<typeof salesOrderLineSchema>;

export const salesOrderFormSchema = z.object({
  customerId: z.string().check(z.minLength(1, "Choose the customer.")),
  locationId: z.string().check(z.minLength(1, "Choose the place the goods are sold from.")),
  occurredAt: requiredText(50, "Enter the order date and time."),
  /** The day the goods are wanted (`YYYY-MM-DD`); empty = the order's own day. Judged by the server, never clamped here. */
  scheduledFor: z
    .string()
    .check(
      z.refine((v) => v.trim() === "" || isCalendarDate(v.trim()), "Enter a real day, or leave it empty."),
    ),
  memo: optionalText(500),
  lines: z.array(salesOrderLineSchema).check(z.minLength(1, "Add at least one product.")),
});

export type SalesOrderFormValues = z.infer<typeof salesOrderFormSchema>;

export const SALES_ORDER_FORM_FIELDS = [
  "customerId",
  "locationId",
  "occurredAt",
  "scheduledFor",
  "memo",
  "lines",
] as const;

export const SALES_ORDER_ERROR_FIELDS: Record<string, FieldErrorRule<SalesOrderFormValues>> = {
  ...dateErrorFields<SalesOrderFormValues>("occurredAt"),
  "SALES.DELIVERY_DATE_INVALID": {
    field: "scheduledFor",
    message:
      "The delivery day cannot be before the day the order is taken, and cannot be more than a year after it. Check the day; a typo in the year is the usual cause.",
  },
  "SALES.CUSTOMER_INACTIVE": {
    field: "customerId",
    message: "This customer is archived or no longer exists. Choose another.",
  },
  "SALES.LOCATION_INACTIVE": {
    field: "locationId",
    message: "This place is archived or no longer exists. Choose another.",
  },
  "SALES.LOCATION_CANNOT_SELL": {
    field: "locationId",
    message: "This place is not set up to sell. Choose another, or switch selling on for it.",
  },
  "SALES.PRODUCT_INACTIVE": {
    field: "lines",
    message: "One of the products is archived or no longer exists. Remove it and try again.",
  },
  "SALES.PRICE_REQUIRED": {
    field: "lines",
    message: "A product has no price for this customer. Enter a price on that line.",
  },
};

export const EMPTY_SALES_LINE: SalesOrderLineValues = {
  productId: "",
  uomId: "",
  quantity: "",
  unitPrice: "",
  priceSource: "",
};

export function salesOrderFormDefaults(
  defaults: { locationId: string; customerId?: string },
  timeZone: string | null,
): SalesOrderFormValues {
  return {
    customerId: defaults.customerId ?? "",
    locationId: defaults.locationId,
    occurredAt: nowLocalInput(timeZone),
    scheduledFor: "",
    memo: "",
    lines: [{ ...EMPTY_SALES_LINE }],
  };
}

/** What a line is worth, exact; `null` while the quantity or the price is missing or not a number. */
export function salesOrderLineAmount(
  line: Pick<SalesOrderLineValues, "quantity" | "unitPrice">,
): string | null {
  if (!QUANTITY.test(line.quantity.trim()) || !PRICE.test(line.unitPrice.trim())) return null;
  return lineTotal(line.quantity.trim(), line.unitPrice.trim());
}

/** The order total over the priced lines so far. */
export function salesOrderFormTotal(lines: readonly SalesOrderLineValues[]): string {
  return sumDecimals(
    lines.flatMap((line) => salesOrderLineAmount(line) ?? []),
    MONEY_SCALE,
  );
}

/** The request: each line's unit is the one chosen, else its product's base unit; the price is the one shown on the form. */
export function toCreateSalesOrderRequest(
  values: SalesOrderFormValues,
  organizationId: string,
  timeZone: string | null,
  uomOf: (productId: string) => string,
): EveryField<CreateSalesOrderRequest> {
  return {
    organizationId,
    locationId: values.locationId,
    customerId: values.customerId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    scheduledFor: values.scheduledFor.trim() || undefined,
    memo: values.memo?.trim() || undefined,
    lines: values.lines.map((line) => ({
      productId: line.productId,
      uomId: line.uomId || uomOf(line.productId),
      quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
      unitPrice: line.unitPrice.trim()
        ? formatDecimal(parseDecimal(line.unitPrice.trim(), MONEY_SCALE), MONEY_SCALE)
        : undefined,
    })),
  };
}

/** The price a line is set to from the order page. */
export const priceLineSchema = z.object({
  unitPrice: z
    .string()
    .check(z.refine((v) => PRICE.test(v.trim()), "Enter the price per unit (up to 4 decimals).")),
});
export type PriceLineValues = z.infer<typeof priceLineSchema>;
