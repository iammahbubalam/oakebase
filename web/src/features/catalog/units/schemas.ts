import * as z from "zod/mini";
import { codeField, requiredText } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";

/** Mirrors `CreateUomRequest`: a code and a name of at most 50 characters. */
export const unitFormSchema = z.object({
  code: codeField(),
  name: requiredText(50, "Enter a name."),
});

export type UnitFormValues = z.infer<typeof unitFormSchema>;

export const UNIT_FORM_FIELDS = ["code", "name"] as const;

export const UNIT_ERROR_FIELDS: Record<string, FieldErrorRule<UnitFormValues>> = {
  "CATALOG.UOM_CODE_TAKEN": {
    field: "code",
    message: "Another unit already uses this code — codes are shared by every organization.",
  },
};
