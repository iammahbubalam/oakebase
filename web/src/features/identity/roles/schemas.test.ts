import { describe, expect, it } from "vitest";
import {
  assignRoleDefaults,
  assignRoleSchema,
  roleFormDefaults,
  roleFormSchema,
  toAssignRoleRequest,
  toSaveRoleRequest,
} from "./schemas";

describe("roleFormSchema", () => {
  const validRole = {
    code: "CASHIER",
    name: "Cashier",
    description: "Counter sales clerk",
    permissions: ["SALES.READ", "SALES.SELL"],
  };

  it("validates valid role input", () => {
    expect(roleFormSchema.safeParse(validRole).success).toBe(true);
  });

  it("rejects empty role name", () => {
    const res = roleFormSchema.safeParse({ ...validRole, name: "" });
    expect(res.success).toBe(false);
  });

  it("rejects empty permissions array", () => {
    const res = roleFormSchema.safeParse({ ...validRole, permissions: [] });
    expect(res.success).toBe(false);
  });

  it("builds SaveRoleRequest", () => {
    const request = toSaveRoleRequest({
      code: " cashier ",
      name: " Cashier ",
      description: "  Counter clerk  ",
      permissions: ["SALES.READ"],
    });
    expect(request).toEqual({
      code: "CASHIER",
      name: "Cashier",
      description: "Counter clerk",
      permissions: ["SALES.READ"],
    });
  });

  it("populates defaults from existing role", () => {
    const defaults = roleFormDefaults({
      id: "r1",
      code: "ADMIN",
      name: "Admin",
      description: "System admin",
      systemRole: false,
      status: "ACTIVE",
      permissions: ["ORGANIZATION.READ"],
      version: 1,
    });
    expect(defaults).toEqual({
      code: "ADMIN",
      name: "Admin",
      description: "System admin",
      permissions: ["ORGANIZATION.READ"],
    });
  });
});

describe("assignRoleSchema", () => {
  const validAssignment = {
    roleId: "role-1",
    scopeType: "BRANCH" as const,
    scopeId: "branch-1",
  };

  it("validates valid assignment input", () => {
    expect(assignRoleSchema.safeParse(validAssignment).success).toBe(true);
  });

  it("rejects empty roleId", () => {
    expect(assignRoleSchema.safeParse({ ...validAssignment, roleId: "" }).success).toBe(false);
  });

  it("rejects empty scopeId", () => {
    expect(assignRoleSchema.safeParse({ ...validAssignment, scopeId: "" }).success).toBe(false);
  });

  it("builds AssignRoleRequest", () => {
    const request = toAssignRoleRequest(validAssignment);
    expect(request).toEqual({
      roleId: "role-1",
      scopeType: "BRANCH",
      scopeId: "branch-1",
    });
  });

  it("sets default scopeId if provided", () => {
    const defaults = assignRoleDefaults("org-123");
    expect(defaults).toEqual({
      roleId: "",
      scopeType: "ORGANIZATION",
      scopeId: "org-123",
    });
  });
});
