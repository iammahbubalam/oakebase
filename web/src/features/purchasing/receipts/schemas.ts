import { INVOICE_STATUS_FILTERS } from "@/domain/invoice-status";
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
import type { ReceivableLine } from "./mappers";

type ReceiveGoodsRequest = components["schemas"]["ReceiveGoodsRequest"];

/** The URL parameters of this list (rule D4). A malformed value reads as "not set", never as an error page. */
export const RECEIPT_FILTERS = {
  q: searchParam(),
  locationId: idParam(),
  orgUnitId: idParam(),
  supplierId: idParam(),
  purchaseOrderId: idParam(),
  from: dateParam(),
  to: dateParam(),
  invoiceStatus: z.optional(z.enum(INVOICE_STATUS_FILTERS)),
};

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const COST = /^[0-9]+(\.[0-9]{1,4})?$/;

/** One row of the receive form: what arrives for one purchase order line (text, as typed). */
const receiveLineSchema = z.object({
  purchaseOrderLineId: z.string(),
  /** Empty or 0 means "nothing of this line arrives now" — the line is not sent. */
  quantity: z.string(),
  unitCost: z
    .string()
    .check(
      z.refine(
        (v) => COST.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) >= 0,
        "Enter the cost per unit (up to 4 decimals).",
      ),
    ),
  batchNo: optionalText(60),
  manufacturedOn: optionalText(10),
  expiresOn: optionalText(10),
});

export type ReceiveLineValues = z.infer<typeof receiveLineSchema>;

/**
 * The receive form. `remaining` is, per row (same order as the lines), what the order still allows — a
 * row may not take more (`PURCHASING.OVER_RECEIPT` is the backend's refusal of the same rule), and at
 * least one row must receive something.
 */
export function receiveFormSchema(remaining: readonly string[]) {
  return z
    .object({
      locationId: z.string().check(z.minLength(1, "Choose the place the goods arrive in.")),
      occurredAt: requiredText(50, "Enter when the goods arrived."),
      memo: optionalText(500),
      lines: z.array(receiveLineSchema),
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
          return fail(`Only ${trimDecimal(open)} still to receive.`);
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

export type ReceiveFormValues = z.infer<ReturnType<typeof receiveFormSchema>>;

export const RECEIVE_FORM_FIELDS = ["locationId", "occurredAt", "memo", "lines"] as const;

export const RECEIVE_ERROR_FIELDS: Record<string, FieldErrorRule<ReceiveFormValues>> = {
  ...dateErrorFields<ReceiveFormValues>("occurredAt"),
  "PURCHASING.OVER_RECEIPT": {
    field: "lines",
    message: "A line would receive more than was ordered. Reload the order to see what is still open.",
  },
  "PURCHASING.PURCHASE_ORDER_NOT_APPROVED": {
    field: "lines",
    message: "This order is no longer open for receiving (it was cancelled, closed or already received).",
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
  "INVENTORY.BATCH_ATTRIBUTES_MISMATCH": {
    field: "lines",
    message:
      "A batch with that number already exists with different dates. Use the same dates, or another number.",
  },
};

/** A fresh form: every open line pre-filled with what is still to receive, at the order's cost. */
export function receiveFormDefaults(
  lines: readonly ReceivableLine[],
  locationId: string,
  timeZone: string | null,
): ReceiveFormValues {
  return {
    locationId,
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: lines.map((line) => ({
      purchaseOrderLineId: line.id,
      quantity: trimDecimal(line.remaining),
      unitCost: trimDecimal(line.unitCost),
      batchNo: "",
      manufacturedOn: "",
      expiresOn: "",
    })),
  };
}

const hasQuantity = (line: ReceiveLineValues) =>
  QUANTITY.test(line.quantity.trim()) && compareDecimals(line.quantity.trim(), "0", QUANTITY_SCALE) > 0;

/** What the rows being received are worth, exact — shown under the table. */
export function receiveFormTotal(lines: readonly ReceiveLineValues[]): string {
  return sumDecimals(
    lines.flatMap((line) =>
      hasQuantity(line) && COST.test(line.unitCost.trim())
        ? lineTotal(line.quantity.trim(), line.unitCost.trim())
        : [],
    ),
    MONEY_SCALE,
  );
}

/** The request: only rows that receive something; batch details only where the product is batch-tracked. */
export function toReceiveGoodsRequest(
  values: ReceiveFormValues,
  purchaseOrderId: string,
  timeZone: string | null,
  rows: readonly ReceivableLine[],
): EveryField<ReceiveGoodsRequest> {
  return {
    purchaseOrderId,
    locationId: values.locationId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: values.memo?.trim() || undefined,
    lines: values.lines.flatMap((line, index) => {
      const row = rows[index];
      if (!row || !hasQuantity(line)) return [];
      return [
        {
          purchaseOrderLineId: line.purchaseOrderLineId,
          uomId: row.uomId,
          quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
          unitCost: formatDecimal(parseDecimal(line.unitCost.trim(), MONEY_SCALE), MONEY_SCALE),
          batchNo: row.batchTracked ? line.batchNo?.trim() || undefined : undefined,
          manufacturedOn: row.batchTracked ? line.manufacturedOn?.trim() || undefined : undefined,
          expiresOn: row.batchTracked ? line.expiresOn?.trim() || undefined : undefined,
        },
      ];
    }),
  };
}
