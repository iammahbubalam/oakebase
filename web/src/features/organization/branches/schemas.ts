import * as z from "zod/mini";
import {
  codeField,
  optionalEmail,
  optionalText,
  orNone,
  requiredText,
  type EveryField,
} from "@/data/forms/fields";
import type { components } from "@/generated/schema";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";

/** Mirrors `CreateBranchRequest` (name ≤ 200, phone ≤ 50, email ≤ 200, address parts). */
export const branchFormSchema = z.object({
  code: codeField(),
  name: requiredText(200, "Enter a name."),
  phone: optionalText(50),
  email: optionalEmail(200),
  line1: optionalText(200),
  line2: optionalText(200),
  city: optionalText(100),
  district: optionalText(100),
  postalCode: optionalText(20),
});

export type BranchFormValues = z.infer<typeof branchFormSchema>;

export const BRANCH_FORM_FIELDS = [
  "code",
  "name",
  "phone",
  "email",
  "line1",
  "line2",
  "city",
  "district",
  "postalCode",
] as const;

export const BRANCH_ERROR_FIELDS: Record<string, FieldErrorRule<BranchFormValues>> = {
  "BRANCH.CODE_TAKEN": {
    field: "code",
    message: "Another branch in this organization already uses this code.",
  },
};

/**
 * The request body: every editable field (a PUT replaces the branch); empty means "none". The
 * country is not on the form: an edit keeps the branch's own, a new branch is in Bangladesh.
 */
export function toBranchRequest(
  values: BranchFormValues,
  country: string | null = "BD",
): EveryField<components["schemas"]["UpdateBranchRequest"]> {
  return {
    name: values.name.trim(),
    phone: orNone(values.phone),
    email: orNone(values.email),
    address: {
      line1: orNone(values.line1),
      line2: orNone(values.line2),
      city: orNone(values.city),
      district: orNone(values.district),
      postalCode: orNone(values.postalCode),
      country: country ?? undefined,
    },
  };
}
