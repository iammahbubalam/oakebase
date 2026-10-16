import * as z from "zod/mini";
import { dateErrorFields } from "@/data/forms/date-errors";
import { optionalText, orNone, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import { MONEY_SCALE, QUANTITY_SCALE, formatDecimal, parseDecimal, trimDecimal } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import { idParam } from "@/lib/url/filter-fields";
import { COUNT_REASONS, COUNT_STATUSES, realBatchId, type StockCount, type StockCountLine } from "./mappers";

type OpenStockCountRequest = components["schemas"]["OpenStockCountRequest"];
type ReplaceStockCountLinesRequest = components["schemas"]["ReplaceStockCountLinesRequest"];
type StockCountLineRequest = components["schemas"]["StockCountLineRequest"];

/** The URL parameters of the counts list (rule D4). */
export const COUNT_FILTERS = {
  locationId: idParam(),
  status: z.optional(z.enum(COUNT_STATUSES)),
};
export type CountFilters = { locationId?: string; status?: (typeof COUNT_STATUSES)[number] };

const QUANTITY = /^[0-9]+(\.[0-9]{1,6})?$/;
const COST = /^[0-9]+(\.[0-9]{1,4})?$/;

// ------------------------------------------------------------------ opening a count

export const openCountFormSchema = z.object({
  locationId: z.string().check(z.minLength(1, "Choose the place to count.")),
  countedAt: z.string().check(z.trim(), z.minLength(1, "Enter when the shelf is being counted.")),
  memo: optionalText(500),
  /** `ALL_STOCKED`: list every product the books hold here, uncounted. `NONE`: start with an empty sheet. */
  prefill: z.enum(["ALL_STOCKED", "NONE"] as const),
});
export type OpenCountFormValues = z.infer<typeof openCountFormSchema>;
export const OPEN_COUNT_FORM_FIELDS = ["locationId", "countedAt", "memo", "prefill"] as const;

export const OPEN_COUNT_ERROR_FIELDS: Record<string, FieldErrorRule<OpenCountFormValues>> = {
  ...dateErrorFields<OpenCountFormValues>("countedAt"),
  "INVENTORY.LOCATION_CANNOT_HOLD_STOCK": {
    field: "locationId",
    message: "This place is not set up to hold stock. Choose another, or ask its manager to switch it on.",
  },
  "INVENTORY.LOCATION_INACTIVE": {
    field: "locationId",
    message: "That place isn't available. Choose another.",
  },
  "INVENTORY.LOCATION_NOT_FOUND": {
    field: "locationId",
    message: "That place was not found, or is not available to you. Choose another.",
  },
};

export function openCountFormDefaults(timeZone: string | null, locationId = ""): OpenCountFormValues {
  return { locationId, countedAt: nowLocalInput(timeZone), memo: "", prefill: "ALL_STOCKED" };
}

export function toOpenCountRequest(
  values: OpenCountFormValues,
  timeZone: string | null,
): EveryField<OpenStockCountRequest> {
  return {
    locationId: values.locationId,
    countedAt: fromLocalInput(values.countedAt, timeZone ?? "UTC"),
    memo: orNone(values.memo),
    prefill: values.prefill,
    lines: undefined,
  };
}

// ------------------------------------------------------------------ the sheet

const REASON_CODES = COUNT_REASONS.map((r) => r.value) as [string, ...string[]];

/** One row of the sheet as typed. The display fields (code, name, batch, expected) ride along so a row is self-contained. */
export const countLineSchema = z.object({
  productId: z.string().check(z.minLength(1, "Choose a product.")),
  productCode: z.string(),
  productName: z.string(),
  batchId: z.string(),
  batchLabel: z.string(),
  /** What the books held at the count time, or "" when this person may not see it (a blind count). */
  expected: z.string(),
  /** Blank = not counted yet. `0` = none found. */
  countedQuantity: z.string(),
  unitCost: z.string(),
  reason: z.string().check(z.refine((v) => v === "" || REASON_CODES.includes(v), "Choose a reason.")),
});
export type CountLineValues = z.infer<typeof countLineSchema>;

export const countSheetSchema = z.object({ lines: z.array(countLineSchema) }).check((ctx) => {
  const seen = new Set<string>();
  ctx.value.lines.forEach((line, index) => {
    const fail = (field: string, message: string) =>
      ctx.issues.push({ code: "custom", message, input: ctx.value, path: ["lines", index, field] });
    const counted = line.countedQuantity.trim();
    if (counted !== "" && !QUANTITY.test(counted))
      fail("countedQuantity", "Enter what was counted (up to 6 decimals), or leave it blank.");
    const cost = line.unitCost.trim();
    if (cost !== "" && !COST.test(cost)) fail("unitCost", "Enter a cost per unit (up to 4 decimals).");
    const key = `${line.productId}|${line.batchId}`;
    if (seen.has(key)) fail("productId", "This product is already on the sheet.");
    seen.add(key);
  });
});
export type CountSheetValues = z.infer<typeof countSheetSchema>;
export const COUNT_SHEET_FIELDS = ["lines"] as const;

export const COUNT_SHEET_ERROR_FIELDS: Record<string, FieldErrorRule<CountSheetValues>> = {
  "INVENTORY.COUNT_LINE_INVALID": {
    field: "lines",
    message: "A line is repeated, negative, or has a reason a count can't give. Check the sheet.",
  },
  "INVENTORY.COUNT_UNIT_COST_REQUIRED": {
    field: "lines",
    message:
      "More was found than the books hold and there is no average cost yet. Enter a unit cost on the lines where you found more.",
  },
  "INVENTORY.COUNT_EMPTY": { field: "lines", message: "Count at least one product before posting." },
  "INVENTORY.COUNT_NOT_FOUND": {
    field: "lines",
    message: "This count was not found, or is not available to you.",
  },
};

/** The sheet as it stands on the server, as form rows. */
export function countSheetDefaults(
  count: StockCount,
  batchLabels: ReadonlyMap<string, string> = new Map(),
): CountSheetValues {
  return { lines: count.lines.map((line) => toSheetLine(line, count.bookQuantityVisible, batchLabels)) };
}

function toSheetLine(
  line: StockCountLine,
  visible: boolean,
  batchLabels: ReadonlyMap<string, string>,
): CountLineValues {
  return {
    productId: line.productId,
    productCode: line.productCode,
    productName: line.productName,
    batchId: realBatchId(line.batchId) ?? "",
    batchLabel: realBatchId(line.batchId) ? (batchLabels.get(line.batchId) ?? "batch") : "",
    expected: visible && line.expectedQuantity !== null ? line.expectedQuantity : "",
    countedQuantity: line.countedQuantity === null ? "" : trimDecimal(line.countedQuantity),
    unitCost: line.unitCost === null ? "" : trimDecimal(line.unitCost),
    reason: line.reason ?? "",
  };
}

export function emptySheetLine(
  product: { id: string; code: string; name: string },
  batch?: { id: string; label: string },
): CountLineValues {
  return {
    productId: product.id,
    productCode: product.code,
    productName: product.name,
    batchId: batch?.id ?? "",
    batchLabel: batch?.label ?? "",
    expected: "",
    countedQuantity: "",
    unitCost: "",
    reason: "",
  };
}

/**
 * The whole sheet, as the server replaces it: every row, counted or not (a row left blank stays *uncounted*, which is not zero).
 * The reason is only sent on a counted row; the cost only when typed.
 */
export function toReplaceLinesRequest(values: CountSheetValues): EveryField<ReplaceStockCountLinesRequest> {
  return {
    countedAt: undefined,
    lines: values.lines.map<EveryField<StockCountLineRequest>>((line) => {
      const counted = line.countedQuantity.trim();
      const cost = line.unitCost.trim();
      return {
        productId: line.productId,
        batchId: orNone(line.batchId),
        countedQuantity:
          counted === "" ? undefined : formatDecimal(parseDecimal(counted, QUANTITY_SCALE), QUANTITY_SCALE),
        unitCost: cost === "" ? undefined : formatDecimal(parseDecimal(cost, MONEY_SCALE), MONEY_SCALE),
        reason: counted === "" ? undefined : (orNone(line.reason) as StockCountLineRequest["reason"]),
      };
    }),
  };
}

/** Rows that carry a count (so there is something to post). */
export function countedRows(values: CountSheetValues): number {
  return values.lines.filter((line) => line.countedQuantity.trim() !== "").length;
}
