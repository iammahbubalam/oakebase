import * as z from "zod/mini";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { isCalendarDate } from "@/domain/datetime";

export const fiscalYearFormSchema = z.object({
  startsOn: z.string().check(z.refine(isCalendarDate, "Enter the first day of the year.")),
});

export type FiscalYearFormValues = z.infer<typeof fiscalYearFormSchema>;

export const FISCAL_YEAR_FORM_FIELDS = ["startsOn"] as const;

export const FISCAL_YEAR_ERROR_FIELDS: Record<string, FieldErrorRule<FiscalYearFormValues>> = {
  "ACCOUNTING.FISCAL_YEAR_OVERLAPS": {
    field: "startsOn",
    message: "A fiscal year already covers part of this year. Years may not overlap.",
  },
};
