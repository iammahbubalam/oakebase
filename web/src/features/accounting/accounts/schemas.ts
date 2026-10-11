import * as z from "zod/mini";
import { codeField, requiredText } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { ACCOUNT_ROLES, ACCOUNT_TYPES, type AccountRole, type AccountType } from "./mappers";

const TYPES = Object.keys(ACCOUNT_TYPES) as [AccountType, ...AccountType[]];
const ROLES = Object.keys(ACCOUNT_ROLES) as [AccountRole, ...AccountRole[]];

const CODE = codeField();

/**
 * Mirrors `CreateAccountRequest` (and `UpdateAccountRequest`, which has fewer fields). `role` and `parentId` are empty
 * strings for "none". The code is checked only when creating: once saved it is shown, never edited.
 */
export function accountFormSchema(editing: boolean) {
  return z
    .object({
      code: z.string(),
      name: requiredText(200, "Enter a name."),
      accountType: z.enum(TYPES),
      normalBalance: z.enum(["DEBIT", "CREDIT"]),
      parentId: z.string(),
      postable: z.boolean(),
      role: z.union([z.literal(""), z.enum(ROLES)]),
    })
    .check((ctx) => {
      if (editing) return;
      const checked = CODE.safeParse(ctx.value.code);
      if (!checked.success) {
        ctx.issues.push({
          code: "custom",
          message: checked.error.issues[0]?.message ?? "Enter a code.",
          input: ctx.value,
          path: ["code"],
        });
      }
    });
}

export type AccountFormValues = z.infer<ReturnType<typeof accountFormSchema>>;

export const ACCOUNT_FORM_FIELDS = [
  "code",
  "name",
  "accountType",
  "normalBalance",
  "parentId",
  "postable",
  "role",
] as const;

export const ACCOUNT_ERROR_FIELDS: Record<string, FieldErrorRule<AccountFormValues>> = {
  "ACCOUNTING.ACCOUNT_CODE_TAKEN": { field: "code", message: "Another account already uses this code." },
  "ACCOUNTING.ACCOUNT_ROLE_TAKEN": {
    field: "role",
    message: "Another account already has this role. A role belongs to exactly one account.",
  },
  "ACCOUNTING.ACCOUNT_PARENT_INVALID": {
    field: "parentId",
    message: "This cannot be its own parent or sit under one of its own sub-accounts.",
  },
};

/** The URL parameters of the chart (rule D4): a malformed value reads as "not set". */
export const ACCOUNT_FILTERS = { status: z.optional(z.enum(["ACTIVE", "ARCHIVED"])) };
