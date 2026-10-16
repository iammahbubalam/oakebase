import * as z from "zod/mini";
import { optionalText, orNone, requiredText, type EveryField } from "@/data/forms/fields";
import { dateErrorFields } from "@/data/forms/date-errors";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import { QUANTITY_SCALE, compareDecimals, formatDecimal, parseDecimal, trimDecimal } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import { idParam } from "@/lib/url/filter-fields";
import { TRANSFER_STATUSES, type TransferLine } from "./mappers";

type OpenTransferRequest = components["schemas"]["OpenTransferRequest"];
type DispatchTransferRequest = components["schemas"]["DispatchTransferRequest"];
type ReceiveTransferRequest = components["schemas"]["ReceiveTransferRequest"];
type TransferStockRequest = components["schemas"]["TransferStockRequest"];

/** The URL parameters of the transfers list (rule D4). */
export const TRANSFER_FILTERS = {
  fromLocationId: idParam(),
  toLocationId: idParam(),
  status: z.optional(z.enum(TRANSFER_STATUSES)),
  q: z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(100))),
};

export type TransferFilters = {
  fromLocationId?: string;
  toLocationId?: string;
  status?: (typeof TRANSFER_STATUSES)[number];
  q?: string;
};

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const positive = (v: string) => QUANTITY.test(v.trim()) && compareDecimals(v.trim(), "0", QUANTITY_SCALE) > 0;

// ------------------------------------------------------------------ new transfer

export const TRANSFER_MODES = ["REQUEST", "SEND", "MOVE"] as const;

const openLineSchema = z.object({
  productId: z.string().check(z.minLength(1, "Choose a product.")),
  quantity: z.string().check(z.refine(positive, "Enter a quantity above zero (up to 6 decimals).")),
});

/**
 * A new transfer: ask for stock to come here (`REQUEST` — the other end then sends what it can), send stock out from here
 * (`SEND` — the other end then confirms what arrived), or move it now (`MOVE` — both ends are the person's own, so it leaves and
 * arrives at once; it takes one product).
 */
export const openTransferFormSchema = z
  .object({
    mode: z.enum(TRANSFER_MODES),
    fromLocationId: z.string().check(z.minLength(1, "Choose where the stock comes from.")),
    toLocationId: z.string().check(z.minLength(1, "Choose where the stock goes.")),
    occurredAt: requiredText(50, "Enter when this is."),
    memo: optionalText(500),
    lines: z.array(openLineSchema).check(z.minLength(1, "Add at least one product.")),
  })
  .check(
    z.refine((v) => v.fromLocationId === "" || v.fromLocationId !== v.toLocationId, {
      message: "Choose two different places.",
      path: ["toLocationId"],
    }),
    z.refine((v) => v.mode !== "MOVE" || v.lines.length === 1, {
      message: "Moving stock now takes one product. Use “Send stock” to send several at once.",
      path: ["lines"],
    }),
  );

export type OpenTransferFormValues = z.infer<typeof openTransferFormSchema>;

export const OPEN_TRANSFER_FORM_FIELDS = [
  "mode",
  "fromLocationId",
  "toLocationId",
  "occurredAt",
  "memo",
  "lines",
] as const;

export const TRANSFER_ERROR_FIELDS: Record<string, FieldErrorRule<OpenTransferFormValues>> = {
  ...dateErrorFields<OpenTransferFormValues>("occurredAt"),
  "INVENTORY.SAME_LOCATION_TRANSFER": { field: "toLocationId", message: "Choose two different places." },
  "INVENTORY.INSUFFICIENT_STOCK": {
    field: "lines",
    message: "The place that sends does not hold enough of a product for this.",
  },
  "INVENTORY.LOCATION_CANNOT_HOLD_STOCK": {
    field: "toLocationId",
    message: "That place is not set up to hold stock. Choose another, or ask its manager to switch it on.",
  },
  "INVENTORY.LOCATION_INACTIVE": {
    field: "toLocationId",
    message: "That place isn't available. Choose another.",
  },
  "INVENTORY.LOCATION_NOT_FOUND": {
    field: "toLocationId",
    message: "That place was not found, or is not available to you. Choose another.",
  },
  "INVENTORY.BATCH_REQUIRED": { field: "lines", message: "A batch-tracked product needs a batch." },
};

export function openTransferFormDefaults(
  timeZone: string | null,
  defaults: { mode?: (typeof TRANSFER_MODES)[number]; fromLocationId?: string; toLocationId?: string } = {},
): OpenTransferFormValues {
  return {
    mode: defaults.mode ?? "REQUEST",
    fromLocationId: defaults.fromLocationId ?? "",
    toLocationId: defaults.toLocationId ?? "",
    occurredAt: nowLocalInput(timeZone),
    memo: "",
    lines: [{ productId: "", quantity: "" }],
  };
}

export function toOpenTransferRequest(
  values: OpenTransferFormValues,
  timeZone: string | null,
): EveryField<OpenTransferRequest> {
  return {
    mode: values.mode === "SEND" ? "SEND" : "REQUEST",
    fromLocationId: values.fromLocationId,
    toLocationId: values.toLocationId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    memo: orNone(values.memo),
    lines: values.lines.map((line) => ({
      productId: line.productId,
      batchId: undefined,
      quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
    })),
  };
}

/** The instant move (`MOVE`): one product, out of one place and into another in a single step. */
export function toMoveNowRequest(
  values: OpenTransferFormValues,
  timeZone: string | null,
): EveryField<TransferStockRequest> {
  const line = values.lines[0];
  return {
    productId: line?.productId ?? "",
    batchId: undefined,
    quantity: formatDecimal(parseDecimal((line?.quantity ?? "0").trim(), QUANTITY_SCALE), QUANTITY_SCALE),
    fromLocationId: values.fromLocationId,
    toLocationId: values.toLocationId,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
  };
}

// ------------------------------------------------------------------ dispatch

const dispatchLineSchema = z.object({ lineNo: z.number(), quantity: z.string(), batchId: z.string() });

/**
 * The sender puts what it really has on the road: per requested line, a quantity up to what was asked for (empty or 0
 * sends none of it) and, for a batch-tracked product, the batch it comes from.
 */
export function dispatchFormSchema(requested: readonly string[]) {
  return z
    .object({
      occurredAt: requiredText(50, "Enter when the stock left."),
      lines: z.array(dispatchLineSchema),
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
        const asked = requested[index] ?? "0";
        if (compareDecimals(text, asked, QUANTITY_SCALE) > 0)
          return fail(`Only ${trimDecimal(asked)} was asked for.`);
        any = true;
      });
      if (!any && !ctx.issues.some((issue) => issue.path?.[0] === "lines")) {
        ctx.issues.push({
          code: "custom",
          message: "Send at least one line.",
          input: ctx.value,
          path: ["lines"],
        });
      }
    });
}

export type DispatchFormValues = z.infer<ReturnType<typeof dispatchFormSchema>>;
export const DISPATCH_FORM_FIELDS = ["occurredAt", "lines"] as const;

export const DISPATCH_ERROR_FIELDS: Record<string, FieldErrorRule<DispatchFormValues>> = {
  ...dateErrorFields<DispatchFormValues>("occurredAt"),
  "INVENTORY.TRANSFER_OVER_DISPATCH": { field: "lines", message: "A line sends more than was asked for." },
  "INVENTORY.INSUFFICIENT_STOCK": {
    field: "lines",
    message: "This place does not hold enough of a product to send that much.",
  },
  "INVENTORY.BATCH_REQUIRED": { field: "lines", message: "A batch-tracked product needs a batch." },
};

export function dispatchFormDefaults(
  lines: readonly TransferLine[],
  timeZone: string | null,
): DispatchFormValues {
  return {
    occurredAt: nowLocalInput(timeZone),
    lines: lines.map((line) => ({
      lineNo: line.lineNo,
      quantity: trimDecimal(line.requestedQuantity),
      batchId: line.batchId ?? "",
    })),
  };
}

export function toDispatchRequest(
  values: DispatchFormValues,
  timeZone: string | null,
): EveryField<DispatchTransferRequest> {
  return {
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    lines: values.lines.flatMap((line) =>
      positive(line.quantity)
        ? [
            {
              lineNo: line.lineNo,
              batchId: orNone(line.batchId),
              quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
            },
          ]
        : [],
    ),
  };
}

// ------------------------------------------------------------------ receive

const receiveLineSchema = z.object({ lineNo: z.number(), quantity: z.string() });

/** The receiver counts what arrived, per dispatched line: any amount from none up to what was sent (the rest is lost in transit). */
export function receiveFormSchema(sent: readonly string[]) {
  return z
    .object({
      occurredAt: requiredText(50, "Enter when the stock arrived."),
      lines: z.array(receiveLineSchema),
    })
    .check((ctx) => {
      ctx.value.lines.forEach((line, index) => {
        const text = line.quantity.trim();
        const fail = (message: string) =>
          ctx.issues.push({ code: "custom", message, input: ctx.value, path: ["lines", index, "quantity"] });
        if (!QUANTITY.test(text)) return fail("Enter what arrived (0 if nothing).");
        const was = sent[index] ?? "0";
        if (compareDecimals(text, was, QUANTITY_SCALE) > 0) fail(`Only ${trimDecimal(was)} was sent.`);
      });
    });
}

export type ReceiveFormValues = z.infer<ReturnType<typeof receiveFormSchema>>;
export const RECEIVE_FORM_FIELDS = ["occurredAt", "lines"] as const;

export const RECEIVE_ERROR_FIELDS: Record<string, FieldErrorRule<ReceiveFormValues>> = {
  ...dateErrorFields<ReceiveFormValues>("occurredAt"),
  "INVENTORY.TRANSFER_OVER_RECEIPT": { field: "lines", message: "A line has more arriving than was sent." },
  "INVENTORY.TRANSFER_RECEIPT_MISMATCH": {
    field: "lines",
    message: "Every line that was sent must be counted once.",
  },
};

export function receiveFormDefaults(
  lines: readonly TransferLine[],
  timeZone: string | null,
): ReceiveFormValues {
  return {
    occurredAt: nowLocalInput(timeZone),
    lines: lines.map((line) => ({
      lineNo: line.lineNo,
      quantity: trimDecimal(line.dispatchedQuantity ?? "0"),
    })),
  };
}

export function toReceiveRequest(
  values: ReceiveFormValues,
  timeZone: string | null,
): EveryField<ReceiveTransferRequest> {
  return {
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    lines: values.lines.map((line) => ({
      lineNo: line.lineNo,
      quantity: formatDecimal(parseDecimal(line.quantity.trim(), QUANTITY_SCALE), QUANTITY_SCALE),
    })),
  };
}
