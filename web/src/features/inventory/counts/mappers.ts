import type { Session } from "@/domain/access";
import {
  MONEY_SCALE,
  QUANTITY_SCALE,
  addDecimals,
  compareDecimals,
  subtractDecimals,
} from "@/domain/decimal";
import type { StatusMeta } from "@/domain/status";
import type { components } from "@/generated/schema";
import { canCountAt, canPostCountAt } from "./policies";

export type StockCount = components["schemas"]["StockCountView"];
export type StockCountLine = StockCount["lines"][number];
export type CountStatus = StockCount["status"];

export const COUNT_STATUS = {
  DRAFT: { label: "Counting", tone: "warning" },
  POSTED: { label: "Posted", tone: "success" },
  CANCELLED: { label: "Cancelled", tone: "neutral" },
} as const satisfies Record<CountStatus, StatusMeta>;

export const COUNT_STATUSES = ["DRAFT", "POSTED", "CANCELLED"] as const;

/** What a shortage can be put down to (the reasons a count line may give — thread B-006). `RECOUNT` is the default. */
export const COUNT_REASONS = [
  { value: "RECOUNT", label: "Recount" },
  { value: "WASTAGE", label: "Wastage" },
  { value: "DAMAGE", label: "Damage" },
  { value: "PROCESS_LOSS", label: "Process loss" },
  { value: "EXPIRY", label: "Expiry" },
  { value: "THEFT", label: "Theft" },
  { value: "OTHER", label: "Other" },
] as const;

export type CountRow = {
  id: string;
  countNo: string;
  status: CountStatus;
  location: { id: string; code: string; name: string };
  occurredAt: string;
  lineCount: number;
};

export function toCountRow(view: StockCount): CountRow {
  return {
    id: view.id,
    countNo: view.countNo,
    status: view.status,
    location: view.location,
    occurredAt: view.occurredAt,
    lineCount: view.lineCount,
  };
}

/** What this person may do with the count now (rule F3: hides only; the server decides). */
export type CountActions = { edit: boolean; cancel: boolean; post: boolean };

export function countActions(session: Session, organizationId: string, count: StockCount): CountActions {
  const draft = count.status === "DRAFT";
  const counter = canCountAt(session, organizationId, count.location.id);
  return {
    edit: draft && counter,
    cancel: draft && counter,
    // Posting needs the right to adjust as well; without it the sheet is blind and the person can only count.
    post: draft && canPostCountAt(session, organizationId, count.location.id),
  };
}

/** The backend's "no batch" marker for stock of a product that is not batch-tracked (it is never a real batch). */
export const NO_BATCH = "00000000-0000-0000-0000-000000000000";

/** The batch a line really names: `null` for the "no batch" marker. */
export function realBatchId(batchId: string | null): string | null {
  return batchId === null || batchId === NO_BATCH ? null : batchId;
}

/** Whether a line has been counted (blank is *not counted* — never read as zero; `0` is "none found"). */
export function isCounted(line: Pick<StockCountLine, "countedQuantity">): boolean {
  return line.countedQuantity !== null;
}

/** What the count finds, summed over the counted lines that show their figures: shortage, overage and what each is worth. */
export type VarianceSummary = { short: string; over: string; shortValue: string; overValue: string };

export function varianceSummary(count: StockCount): VarianceSummary | null {
  if (!count.bookQuantityVisible) return null;
  let short = "0";
  let over = "0";
  let shortValue = "0";
  let overValue = "0";
  for (const line of count.lines) {
    if (line.variance === null) continue;
    const sign = compareDecimals(line.variance, "0", QUANTITY_SCALE);
    const value = line.varianceValue ?? "0";
    if (sign < 0) {
      short = addDecimals(short, subtractDecimals("0", line.variance, QUANTITY_SCALE), QUANTITY_SCALE);
      shortValue = addDecimals(shortValue, subtractDecimals("0", value, MONEY_SCALE), MONEY_SCALE);
    } else if (sign > 0) {
      over = addDecimals(over, line.variance, QUANTITY_SCALE);
      overValue = addDecimals(overValue, value, MONEY_SCALE);
    }
  }
  return { short, over, shortValue, overValue };
}

/** Counted minus expected, exact — for the live preview while typing; `null` when either side is unknown (blind, or not counted yet). */
export function previewVariance(expected: string | null, counted: string): string | null {
  if (expected === null || counted.trim() === "") return null;
  if (!/^[0-9]+(\.[0-9]{1,6})?$/.test(counted.trim())) return null;
  return subtractDecimals(counted.trim(), expected, QUANTITY_SCALE);
}
