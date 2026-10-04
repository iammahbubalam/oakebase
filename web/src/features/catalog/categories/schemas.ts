import * as z from "zod/mini";
import { codeField, optionalText, requiredText } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";

/** The category form, mirroring `CreateCategoryRequest` (code, name ≤ 100, description ≤ 500). */
export const categoryFormSchema = z.object({
  code: codeField(),
  name: requiredText(100, "Enter a name."),
  description: optionalText(500),
});

export type CategoryFormValues = z.infer<typeof categoryFormSchema>;

export const CATEGORY_FORM_FIELDS = ["code", "name", "description"] as const;

/** Business-rule errors that belong to a field, in the error catalog's words. */
export const CATEGORY_ERROR_FIELDS: Record<string, FieldErrorRule<CategoryFormValues>> = {
  "CATALOG.CATEGORY_CODE_TAKEN": {
    field: "code",
    message: "Another category in this organization already uses this code.",
  },
};
