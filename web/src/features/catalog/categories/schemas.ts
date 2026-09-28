import * as z from "zod/mini";
import { CODE_MAX_LENGTH, CODE_PATTERN, CODE_RULE_MESSAGE } from "@/domain/code";

/** The category form, mirroring `CreateCategoryRequest` (code, name ≤ 100, description ≤ 500). */
export const categoryFormSchema = z.object({
  code: z
    .string()
    .check(
      z.trim(),
      z.minLength(1, "Enter a code."),
      z.maxLength(CODE_MAX_LENGTH, `At most ${CODE_MAX_LENGTH} characters.`),
      z.regex(CODE_PATTERN, CODE_RULE_MESSAGE),
    ),
  name: z
    .string()
    .check(z.trim(), z.minLength(1, "Enter a name."), z.maxLength(100, "At most 100 characters.")),
  description: z.string().check(z.maxLength(500, "At most 500 characters.")),
});

export type CategoryFormValues = z.infer<typeof categoryFormSchema>;

/** Business-rule errors that belong to a field, in the error catalog's words. */
export const CATEGORY_ERROR_FIELDS: Record<string, { field: keyof CategoryFormValues; message: string }> = {
  "CATALOG.CATEGORY_CODE_TAKEN": {
    field: "code",
    message: "Another category in this organization already uses this code.",
  },
};
