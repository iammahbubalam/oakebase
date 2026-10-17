import { INVOICE_STATUS_FILTERS, type InvoiceStatusFilter } from "@/domain/invoice-status";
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
  trimDecimal,
} from "@/domain/decimal";
import type { components } from "@/generated/schema";
import type { DeliverableLine } from "./mappers";

type RecordDeliveryRequest = components["schemas"]["RecordDeliveryRequest"];

/** The URL parameters of the deliveries list (rule D4). A malformed value reads as "not set", never as an error page. */
export const DELIVERY_FILTERS = {
  q: searchParam(),
  locationId: idParam(),
  orgUnitId: idParam(),
  customerId: idParam(),
  salesOrderId: idParam(),
  from: dateParam(),
  to: dateParam(),
  invoiceStatus: z.optional(z.enum(INVOICE_STATUS_FILTERS)),
};

export type DeliveryFilters = {
  locationId?: string;
  orgUnitId?: string;
  q?: string;
  customerId?: string;
  salesOrderId?: string;
  from?: string;
  to?: string;
  invoiceStatus?: InvoiceStatusFilter;
};

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;

/** One row of the deliver form: what leaves for one order line (text, as typed). Empty or 0 means "not delivered now". */
const deliverLineSchema = z.object({ salesOrderLineId: z.string(), quantity: z.string() });

export type DeliverLineValues = z.infer<typeof deliverLineSchema>;

/**
 * The deliver form. `remaining` is, per row (same order as the lines), what the order still has open: a row
 * may not take more (`SALES.OVER_DELIVERY` is the backend's refusal of the same rule), and at least one row
 * must deliver something.
 */
export function deliverFormSchema(remaining: readonly string[]) {
  return z
    .object({
      occurredAt: requiredText(50, "Enter when the goods left."),
      memo: optionalText(500),
      lines: z.array(deliverLineSchema),
    })
    .check((ctx) => {
      let any = false;
      ctx.value.lines.forEach((line, index) => {
        const text = line.quantity.trim();
        if (text === "") return;
        const fail = (message: string) =>
          ctx.issues.push({ code: "custom", message, input: ctx.value, path: ["lines", index, "quantity"] });
        if (!QUANTITY.test(text)) return fail("Enter a quantity (up to 6 decimals).");
        if (compareDecimals(text, "0", QUANTITY_SCALE) === 0) return;
        const open = remaining[index] ?? "0";
        if (compareDecimals(text, open, QUANTITY_SCALE) > 0)
          return fail(`Only ${trimDecimal(open)} still to deliver.`);
        any = true;
      });
      if (!any && !ctx.issues.some((issue) => issue.path?.[0] === "lines")) {
        ctx.issues.push({
          code: "custom",
          message: "Enter a quantity for at least one line.",
          input: ctx.value,
          path: ["lines"],
        });
      }
    });
}

export type DeliverFormValues = z.infer<ReturnType<typeof deliverFormSchema>>;

export const DELIVER_FORM_FIELDS = ["occurredAt", "memo", "lines"] as const;

export const DELIVER_ERROR_FIELDS: Record<string, FieldErrorRule<DeliverFormValues>> = {
  ...dateErrorFields<DeliverFormValues>("occurredAt"),
  "SALES.OVER_DELIVERY": {
    field: "lines",
    message: "A line would deliver more than was ordered. Reload the order to see what is still open.",
  },
  "SALES.SALES_ORDER_NOT_CONFIRMED": {
    field: "lines",
    message: "This order is no longer open for delivery (it was cancelled, closed or already delivered).",
  },
  "SALES.DELIVERY_RESERVATION_INSUFFICIENT": {
    field: "lines",
    message:
      "The stock reserved for this order no longer covers this delivery. Check the order's reservations.",
  },
};

/** A fresh form: every open line pre-filled with what is still to deliver, dated now in the organization's clock. */
export function deliverFormDefaults(
  lines: readonly DeliverableLine[],
  timeZone: string | null,
): DeliverFormValues {
  return {
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: lines.map((line) => ({ salesOrderLineId: line.id, quantity: trimDecimal(line.remaining) })),
  };
}

const delivers = (line: DeliverLineValues) =>
  QUANTITY.test(line.quantity.trim()) && compareDecimals(line.quantity.trim(), "0", QUANTITY_SCALE) > 0;

/** What the rows being delivered are worth at the order's prices, exact. */
export function deliveryValue(lines: readonly DeliverLineValues[], rows: readonly DeliverableLine[]): string {
  return sumDecimals(
    lines.flatMap((line, index) => {
      const price = rows[index]?.unitPrice;
      return delivers(line) && price ? lineTotal(line.quantity.trim(), price) : [];
    }),
    MONEY_SCALE,
  );
}

/** The request: only rows that deliver something, at the backend's scale, with the zone's instant. */
export function toRecordDeliveryRequest(
  values: DeliverFormValues,
  salesOrderId: string,
  timeZone: string | null,
): EveryField<RecordDeliveryRequest> {
  return {
    salesOrderId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    lines: values.lines.flatMap((line) =>
      delivers(line)
        ? [
            {
              salesOrderLineId: line.salesOrderLineId,
              quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
            },
          ]
        : [],
    ),
  };
}
