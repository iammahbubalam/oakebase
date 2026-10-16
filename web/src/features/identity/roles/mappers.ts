import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

export type RoleView = components["schemas"]["RoleView"];
export type AssignmentView = components["schemas"]["AssignmentView"];

export type ScopeType = AssignmentView["scopeType"];

export const SCOPE_TYPE_LABELS: Record<ScopeType, string> = {
  ORGANIZATION: "Organization",
  ORG_UNIT: "Org unit",
  LOCATION: "Location",
};

export type RoleRow = {
  id: string;
  code: string;
  name: string;
  description: string | null;
  systemRole: boolean;
  status: LifecycleStatus;
  permissionCount: number;
  version: number;
};

export function toRoleRow(view: RoleView): RoleRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    description: view.description,
    systemRole: view.systemRole,
    status: view.status,
    permissionCount: view.permissions.length,
    version: view.version,
  };
}

export type RoleDetail = {
  id: string;
  code: string;
  name: string;
  description: string | null;
  systemRole: boolean;
  status: LifecycleStatus;
  permissions: string[];
  version: number;
};

export function toRoleDetail(view: RoleView): RoleDetail {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    description: view.description,
    systemRole: view.systemRole,
    status: view.status,
    permissions: view.permissions,
    version: view.version,
  };
}

export type AssignmentRow = {
  id: string;
  accountId: string;
  roleId: string;
  roleCode: string;
  roleName: string;
  scopeType: ScopeType;
  scopeId: string;
  scopeCode: string;
  scopeName: string;
  grantedBy: string | null;
  grantedAt: string;
};

export function toAssignmentRow(view: AssignmentView): AssignmentRow {
  return {
    id: view.id,
    accountId: view.accountId,
    roleId: view.roleId,
    roleCode: view.roleCode,
    roleName: view.roleName,
    scopeType: view.scopeType,
    scopeId: view.scopeId,
    scopeCode: view.scopeCode,
    scopeName: view.scopeName,
    grantedBy: view.grantedBy,
    grantedAt: view.grantedAt,
  };
}
