import type { FieldValues, Path } from "react-hook-form";
import type { FieldErrorRule } from "./use-submit-form";

/**
 * The refusals a *business date* can meet, placed on the date field in plain words — never clamped or corrected in the browser
 * (the server decides what dates it believes; core plan 27 / thread B-005). Spread into a document form's error table:
 * `...dateErrorFields<MyFormValues>("occurredAt")`. The four codes:
 * - `COMMON.DATE_TOO_FAR_AHEAD` / `COMMON.DATE_TOO_FAR_BACK` — a typo in the year is the usual cause;
 * - `ACCOUNTING.PERIOD_CLOSED` / `ACCOUNTING.NO_PERIOD_FOR_DATE` — the books do not take that date (thread B-004).
 */
export const DATE_REFUSAL_MESSAGES = {
  "COMMON.DATE_TOO_FAR_AHEAD": "That date is too far ahead. Check the year.",
  "COMMON.DATE_TOO_FAR_BACK":
    "That date is too far back to record. Check the year, or ask an administrator to record it.",
  "ACCOUNTING.PERIOD_CLOSED":
    "That date falls in a closed accounting period. Choose a date in an open period.",
  "ACCOUNTING.NO_PERIOD_FOR_DATE":
    "No fiscal year covers that date. An accountant has to create the year first.",
} as const;

export function dateErrorFields<V extends FieldValues>(field: Path<V>): Record<string, FieldErrorRule<V>> {
  return Object.fromEntries(
    Object.entries(DATE_REFUSAL_MESSAGES).map(([code, message]) => [code, { field, message }]),
  );
}
