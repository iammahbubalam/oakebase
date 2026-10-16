import { describe, expect, it } from "vitest";
import {
  SCOPE_TYPE_LABELS,
  toAssignmentRow,
  toRoleDetail,
  toRoleRow,
  type AssignmentView,
  type RoleView,
} from "./mappers";

const sampleRoleView: RoleView = {
  id: "role-1",
  code: "STOREKEEPER",
  name: "Storekeeper",
  description: "Manages warehouse stock movements and counts",
  systemRole: false,
  status: "ACTIVE",
  permissions: ["INVENTORY.READ", "INVENTORY.ADJUST", "INVENTORY.TRANSFER"],
  version: 1,
};

const sampleAssignmentView: AssignmentView = {
  id: "assign-1",
  accountId: "user-1",
  roleId: "role-1",
  roleCode: "STOREKEEPER",
  roleName: "Storekeeper",
  scopeType: "LOCATION",
  scopeId: "wh-1",
  scopeCode: "WH-MAIN",
  scopeName: "Main Warehouse",
  grantedBy: "admin-1",
  grantedAt: "2026-10-05T12:00:00.000Z",
};

describe("roles mappers", () => {
  it("maps RoleView to RoleRow", () => {
    expect(toRoleRow(sampleRoleView)).toEqual({
      id: "role-1",
      code: "STOREKEEPER",
      name: "Storekeeper",
      description: "Manages warehouse stock movements and counts",
      systemRole: false,
      status: "ACTIVE",
      permissionCount: 3,
      version: 1,
    });
  });

  it("maps RoleView to RoleDetail", () => {
    expect(toRoleDetail(sampleRoleView)).toEqual({
      id: "role-1",
      code: "STOREKEEPER",
      name: "Storekeeper",
      description: "Manages warehouse stock movements and counts",
      systemRole: false,
      status: "ACTIVE",
      permissions: ["INVENTORY.READ", "INVENTORY.ADJUST", "INVENTORY.TRANSFER"],
      version: 1,
    });
  });

  it("maps AssignmentView to AssignmentRow", () => {
    expect(toAssignmentRow(sampleAssignmentView)).toEqual({
      id: "assign-1",
      accountId: "user-1",
      roleId: "role-1",
      roleCode: "STOREKEEPER",
      roleName: "Storekeeper",
      scopeType: "LOCATION",
      scopeId: "wh-1",
      scopeCode: "WH-MAIN",
      scopeName: "Main Warehouse",
      grantedBy: "admin-1",
      grantedAt: "2026-10-05T12:00:00.000Z",
    });
  });

  it("has labels for all scope types", () => {
    expect(SCOPE_TYPE_LABELS).toEqual({
      ORGANIZATION: "Organization",
      ORG_UNIT: "Org unit",
      LOCATION: "Location",
    });
  });
});
