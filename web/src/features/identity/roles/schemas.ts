import * as z from "zod/mini";
import { codeField, optionalText, orNone, requiredText, type EveryField } from "@/data/forms/fields";
import type { FieldErrorRule } from "@/data/forms/use-submit-form";
import { normalizeCode } from "@/domain/code";
import type { components } from "@/generated/schema";
import type { RoleDetail, ScopeType } from "./mappers";

type SaveRoleRequest = components["schemas"]["SaveRoleRequest"];
type AssignRoleRequest = components["schemas"]["AssignRoleRequest"];

export const roleFormSchema = z.object({
  code: codeField(),
  name: requiredText(100, "Enter a role name."),
  description: optionalText(500),
  permissions: z.array(z.string()).check(z.minLength(1, "Select at least one permission.")),
});

export type RoleFormValues = z.infer<typeof roleFormSchema>;

export const ROLE_FORM_FIELDS = ["code", "name", "description", "permissions"] as const;

export const ROLE_ERROR_FIELDS: Record<string, FieldErrorRule<RoleFormValues>> = {
  "IDENTITY.ROLE_CODE_TAKEN": {
    field: "code",
    message: "Another role in this organization already uses this code.",
  },
  "IDENTITY.ROLE_EXCEEDS_YOUR_PERMISSIONS": {
    field: "permissions",
    message: "You can only put permissions in a role that you hold yourself.",
  },
  "IDENTITY.PERMISSIONS_RESTRICTED": {
    field: "permissions",
    message: "Only the system owner can give access-management permissions.",
  },
  "IDENTITY.ROLE_EMPTY": {
    field: "permissions",
    message: "A role must contain at least one permission.",
  },
};

export function roleFormDefaults(role?: RoleDetail | null): RoleFormValues {
  return {
    code: role?.code ?? "",
    name: role?.name ?? "",
    description: role?.description ?? "",
    permissions: role?.permissions ?? [],
  };
}

export function toSaveRoleRequest(values: RoleFormValues): EveryField<SaveRoleRequest> {
  return {
    code: values.code.trim() ? normalizeCode(values.code) : undefined,
    name: values.name.trim(),
    description: orNone(values.description),
    permissions: values.permissions,
  };
}

export const assignRoleSchema = z.object({
  roleId: z.string().check(z.minLength(1, "Select a role.")),
  scopeType: z.enum(["ORGANIZATION", "ORG_UNIT", "LOCATION"] as const),
  scopeId: z.string().check(z.minLength(1, "Choose where the role applies.")),
});

export type AssignRoleFormValues = z.infer<typeof assignRoleSchema>;

export const ASSIGN_ROLE_FORM_FIELDS = ["roleId", "scopeType", "scopeId"] as const;

export const ASSIGN_ROLE_ERROR_FIELDS: Record<string, FieldErrorRule<AssignRoleFormValues>> = {
  "IDENTITY.ASSIGNMENT_EXISTS": {
    field: "roleId",
    message: "This role is already assigned to this user at this scope.",
  },
  "IDENTITY.ROLE_EXCEEDS_YOUR_PERMISSIONS": {
    field: "roleId",
    message: "You can only give a role whose permissions you hold at that place.",
  },
  "IDENTITY.PERMISSIONS_RESTRICTED": {
    field: "roleId",
    message: "Only the system owner can give access-management permissions.",
  },
  "IDENTITY.SCOPE_NOT_FOUND": {
    field: "scopeId",
    message: "The selected scope was not found or is not accessible.",
  },
  "IDENTITY.CANNOT_ASSIGN_TO_SELF": {
    field: "roleId",
    message: "Another administrator has to assign this role — it keeps who granted it on record.",
  },
};

export function assignRoleDefaults(defaultScopeId?: string): AssignRoleFormValues {
  return {
    roleId: "",
    scopeType: "ORGANIZATION",
    scopeId: defaultScopeId ?? "",
  };
}

export function toAssignRoleRequest(values: AssignRoleFormValues): EveryField<AssignRoleRequest> {
  return {
    roleId: values.roleId,
    scopeType: values.scopeType as ScopeType,
    scopeId: values.scopeId,
  };
}
