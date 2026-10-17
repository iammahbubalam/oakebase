import * as z from "zod/mini";
import { requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import type { components } from "@/generated/schema";

type CreateUserRequest = components["schemas"]["CreateUserRequest"];
/**
 * A courtesy check before the server's own policy (core plan 33): at least 8 characters, and at most 72 *bytes* (BCrypt ignores the
 * rest, and a Bangla letter is 3 bytes). The server is the judge of the rest (common passwords, the username inside it, runs): its
 * sentence is shown at the field (`IDENTITY.PASSWORD_TOO_WEAK`).
 */
const PASSWORD = z.string().check(
  z.minLength(8, "Enter at least 8 characters."),
  z.refine(
    (v) => new TextEncoder().encode(v).length <= 72,
    "That is too long: at most 72 bytes (about 24 Bangla letters).",
  ),
);

type ChangePasswordRequest = components["schemas"]["ChangePasswordRequest"];

export const USER_FILTERS = {
  q: z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(100))),
};

export type UserFilters = { q?: string };

export const createUserSchema = z.object({
  username: z.string().check(z.trim(), z.minLength(3, "Enter at least 3 characters."), z.maxLength(50)),
  displayName: requiredText(200, "Enter a display name."),
  password: PASSWORD,
});

export type CreateUserFormValues = z.infer<typeof createUserSchema>;

export const changePasswordSchema = z.object({
  password: PASSWORD,
});

export type ChangePasswordFormValues = z.infer<typeof changePasswordSchema>;

export const CREATE_USER_FORM_FIELDS = ["username", "displayName", "password"] as const;

export const CHANGE_PASSWORD_FORM_FIELDS = ["password"] as const;

/** The server's refusal of a weak password lands at the password field, in the server's words (they name the rule broken). */
export const CHANGE_PASSWORD_ERROR_FIELDS: Record<string, FieldErrorRule<ChangePasswordFormValues>> = {
  "IDENTITY.PASSWORD_TOO_WEAK": { field: "password" },
};

export const USER_ERROR_FIELDS: Record<string, FieldErrorRule<CreateUserFormValues>> = {
  "IDENTITY.PASSWORD_TOO_WEAK": { field: "password" },
  "IDENTITY.USERNAME_TAKEN": {
    field: "username",
    message: "Another user already has this username.",
  },
};

export function createUserDefaults(): CreateUserFormValues {
  return { username: "", displayName: "", password: "" };
}

export function toCreateUserRequest(values: CreateUserFormValues): EveryField<CreateUserRequest> {
  return {
    username: values.username.trim(),
    displayName: values.displayName.trim(),
    password: values.password,
  };
}

export function toChangePasswordRequest(values: ChangePasswordFormValues): EveryField<ChangePasswordRequest> {
  return { password: values.password };
}
