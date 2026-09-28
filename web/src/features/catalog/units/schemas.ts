import * as z from "zod/mini";
import { CODE_MAX_LENGTH, CODE_PATTERN, CODE_RULE_MESSAGE } from "@/domain/code";

/** Mirrors `CreateUomRequest`: a code and a name of at most 50 characters. */
export const unitFormSchema = z.object({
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
    .check(z.trim(), z.minLength(1, "Enter a name."), z.maxLength(50, "At most 50 characters.")),
});

export type UnitFormValues = z.infer<typeof unitFormSchema>;

export const UNIT_ERROR_FIELDS: Record<string, { field: keyof UnitFormValues; message: string }> = {
  "CATALOG.UOM_CODE_TAKEN": {
    field: "code",
    message: "Another unit already uses this code — codes are shared by every organization.",
  },
};
