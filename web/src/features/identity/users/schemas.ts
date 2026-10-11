import * as z from "zod/mini";
import { requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import type { components } from "@/generated/schema";

type CreateUserRequest = components["schemas"]["CreateUserRequest"];
type ChangePasswordRequest = components["schemas"]["ChangePasswordRequest"];

export const USER_FILTERS = {
  q: z.optional(z.string().check(z.trim(), z.minLength(1), z.maxLength(100))),
};

export type UserFilters = { q?: string };

export const createUserSchema = z.object({
  username: z.string().check(z.trim(), z.minLength(3, "Enter at least 3 characters."), z.maxLength(50)),
  displayName: requiredText(200, "Enter a display name."),
  password: z.string().check(z.minLength(5, "Enter at least 5 characters."), z.maxLength(72)),
});

export type CreateUserFormValues = z.infer<typeof createUserSchema>;

export const changePasswordSchema = z.object({
  password: z.string().check(z.minLength(5, "Enter at least 5 characters."), z.maxLength(72)),
});

export type ChangePasswordFormValues = z.infer<typeof changePasswordSchema>;

export const CREATE_USER_FORM_FIELDS = ["username", "displayName", "password"] as const;

export const CHANGE_PASSWORD_FORM_FIELDS = ["password"] as const;

export const USER_ERROR_FIELDS: Record<string, FieldErrorRule<CreateUserFormValues>> = {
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
