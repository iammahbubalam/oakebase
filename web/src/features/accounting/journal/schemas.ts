import * as z from "zod/mini";
import { optionalText, requiredText, type EveryField } from "@/data/forms/fields";
import { dateErrorFields } from "@/data/forms/date-errors";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { fromLocalInput, nowLocalInput } from "@/domain/datetime";
import { MONEY_SCALE, compareDecimals, formatDecimal, parseDecimal, sumDecimals } from "@/domain/decimal";
import type { components } from "@/generated/schema";
import { dateParam, idParam } from "@/lib/url/filter-fields";
import { FILTERABLE_SOURCE_TYPES } from "./source-document";

type CreateJournalEntryRequest = components["schemas"]["CreateJournalEntryRequest"];

/** The URL parameters of the journal (rule D4): a malformed value reads as "not set". */
export const JOURNAL_FILTERS = {
  from: dateParam(),
  to: dateParam(),
  accountId: idParam(),
  locationId: idParam(),
  orgUnitId: idParam(),
  sourceDocType: z.optional(z.enum(FILTERABLE_SOURCE_TYPES as [string, ...string[]])),
};

export type JournalFilters = {
  from?: string;
  to?: string;
  accountId?: string;
  locationId?: string;
  orgUnitId?: string;
  sourceDocType?: string;
};

const AMOUNT = /^[0-9]+(\.[0-9]{1,4})?$/;
const isAmount = (v: string) => AMOUNT.test(v.trim()) && compareDecimals(v.trim(), "0", MONEY_SCALE) > 0;

/** One line of a manual entry: an account and an amount on exactly one side. */
export const journalLineSchema = z
  .object({
    accountId: z.string().check(z.minLength(1, "Choose an account.")),
    debit: z.string(),
    credit: z.string(),
    description: optionalText(500),
  })
  .check((ctx) => {
    const { debit, credit } = ctx.value;
    const hasDebit = debit.trim() !== "";
    const hasCredit = credit.trim() !== "";
    const fail = (path: string, message: string) =>
      ctx.issues.push({ code: "custom", message, input: ctx.value, path: [path] });
    if (hasDebit && hasCredit) fail("credit", "A line is a debit or a credit, not both.");
    else if (!hasDebit && !hasCredit) fail("debit", "Enter a debit or a credit.");
    else if (hasDebit && !isAmount(debit)) fail("debit", "Enter an amount above 0 (up to 4 decimals).");
    else if (hasCredit && !isAmount(credit)) fail("credit", "Enter an amount above 0 (up to 4 decimals).");
  });

export type JournalLineValues = z.infer<typeof journalLineSchema>;

export const ENTRY_KINDS = ["MANUAL", "OPENING_BALANCE"] as const;

/** The totals of the lines typed so far: each side, exact (a line that is not a valid amount counts as 0). */
export function journalTotals(lines: readonly Pick<JournalLineValues, "debit" | "credit">[]) {
  const side = (pick: (l: Pick<JournalLineValues, "debit" | "credit">) => string) =>
    sumDecimals(
      lines.map((l) => (AMOUNT.test(pick(l).trim()) ? pick(l).trim() : "0")),
      MONEY_SCALE,
    );
  const debit = side((l) => l.debit);
  const credit = side((l) => l.credit);
  return {
    debit,
    credit,
    balanced:
      compareDecimals(debit, credit, MONEY_SCALE) === 0 && compareDecimals(debit, "0", MONEY_SCALE) > 0,
  };
}

export const journalFormSchema = z
  .object({
    /** Optional: an entry can belong to the whole company, or be tagged with the place it concerns. */
    locationId: z.string(),
    /** Optional: or with the org unit responsible (the server stamps both on every line). */
    orgUnitId: z.string(),
    occurredAt: requiredText(50, "Enter the date and time of the entry."),
    sourceDocType: z.enum(ENTRY_KINDS),
    memo: optionalText(500),
    lines: z.array(journalLineSchema).check(z.minLength(2, "An entry needs at least two lines.")),
  })
  .check((ctx) => {
    const { debit, credit, balanced } = journalTotals(ctx.value.lines);
    if (!balanced && ctx.value.lines.every((l) => isAmount(l.debit || l.credit))) {
      ctx.issues.push({
        code: "custom",
        message: `Debits ${debit} and credits ${credit} must be equal.`,
        input: ctx.value,
        path: ["lines"],
      });
    }
  });

export type JournalFormValues = z.infer<typeof journalFormSchema>;

export const JOURNAL_FORM_FIELDS = [
  "locationId",
  "orgUnitId",
  "occurredAt",
  "sourceDocType",
  "memo",
  "lines",
] as const;

export const JOURNAL_ERROR_FIELDS: Record<string, FieldErrorRule<JournalFormValues>> = {
  ...dateErrorFields<JournalFormValues>("occurredAt"),
  "ACCOUNTING.JOURNAL_NOT_BALANCED": { field: "lines", message: "Debits and credits are not equal." },
  "ACCOUNTING.JOURNAL_TOO_FEW_LINES": { field: "lines", message: "An entry needs at least two lines." },
  "ACCOUNTING.ACCOUNT_NOT_POSTABLE": {
    field: "lines",
    message: "A line names a heading or an archived account. Only postable, active accounts take lines.",
  },
  "ACCOUNTING.JOURNAL_LINE_DEBIT_XOR_CREDIT": {
    field: "lines",
    message: "Each line is a debit or a credit, not both.",
  },
  "ACCOUNTING.NO_PERIOD_FOR_DATE": {
    field: "occurredAt",
    message: "No fiscal period covers this date. Create the fiscal year first.",
  },
  "ACCOUNTING.PERIOD_CLOSED": {
    field: "occurredAt",
    message: "The fiscal period this date falls in is closed. Reopen it, or choose a date in an open period.",
  },
};

export const EMPTY_JOURNAL_LINE: JournalLineValues = {
  accountId: "",
  debit: "",
  credit: "",
  description: "",
};

export function journalFormDefaults(locationId: string, timeZone: string | null): JournalFormValues {
  return {
    locationId,
    orgUnitId: "",
    occurredAt: nowLocalInput(timeZone),
    sourceDocType: "MANUAL",
    memo: "",
    lines: [{ ...EMPTY_JOURNAL_LINE }, { ...EMPTY_JOURNAL_LINE }],
  };
}

/** The request: amounts at the backend's scale, the instant in the organization's zone, an empty side sent as 0. */
export function toCreateJournalRequest(
  values: JournalFormValues,
  organizationId: string,
  timeZone: string | null,
): EveryField<CreateJournalEntryRequest> {
  const money = (v: string) => formatDecimal(parseDecimal(v.trim() || "0", MONEY_SCALE), MONEY_SCALE);
  return {
    organizationId,
    locationId: values.locationId || undefined,
    orgUnitId: values.orgUnitId || undefined,
    occurredAt: fromLocalInput(values.occurredAt, timeZone ?? "UTC"),
    sourceDocType: values.sourceDocType,
    memo: values.memo?.trim() || undefined,
    lines: values.lines.map((line) => ({
      accountId: line.accountId,
      debit: money(line.debit),
      credit: money(line.credit),
      customerId: undefined,
      supplierId: undefined,
      projectId: undefined,
      dimensions: undefined,
      description: line.description?.trim() || undefined,
    })),
  };
}

/** The reversal asks only when it is dated. */
export const reverseFormSchema = z.object({
  occurredAt: requiredText(50, "Enter the date and time of the reversal."),
});
export type ReverseFormValues = z.infer<typeof reverseFormSchema>;

export const REVERSE_ERROR_FIELDS: Record<string, FieldErrorRule<ReverseFormValues>> = {
  ...dateErrorFields<ReverseFormValues>("occurredAt"),
  "ACCOUNTING.NO_PERIOD_FOR_DATE": { field: "occurredAt", message: "No fiscal period covers this date." },
  "ACCOUNTING.PERIOD_CLOSED": {
    field: "occurredAt",
    message: "The fiscal period this date falls in is closed. Reopen it, or choose another date.",
  },
};
