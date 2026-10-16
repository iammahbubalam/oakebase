import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { AssignmentRow } from "../mappers";
import { AssignRoleForm } from "./assign-role-dialog.client";
import { UserAssignments } from "./user-assignments";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn(), back: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() },
}));

const POST = vi.fn();
const DELETE = vi.fn();

vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      GET: vi.fn(),
      POST: (...a: unknown[]) => POST(...a),
      PUT: vi.fn(),
      DELETE: (...a: unknown[]) => DELETE(...a),
    },
    unwrap: dataOrThrow,
  };
});

const reply = (status: number, body: object) =>
  status < 300
    ? { data: body, response: new Response(null, { status }) }
    : { error: body, response: new Response(null, { status }) };

const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={testQueryClient()}>{ui}</QueryClientProvider>);

const sampleRoles = [{ id: "role-1", code: "CASHIER", name: "Cashier" }];
const sampleLocations = [{ id: "loc-1", label: "Dhaka shop (DHK)" }];
const sampleOrgUnits = [{ id: "ou-1", label: "Dhaka region (DHK-R)" }];

const sampleAssignment: AssignmentRow = {
  id: "asgn-1",
  accountId: "user-1",
  roleId: "role-1",
  roleCode: "CASHIER",
  roleName: "Cashier",
  scopeType: "LOCATION",
  scopeId: "loc-1",
  scopeCode: "DHK",
  scopeName: "Dhaka shop",
  grantedBy: "admin-1",
  grantedAt: "2026-10-05T10:00:00Z",
};

describe("UserAssignments", () => {
  afterEach(() => {
    cleanup();
    DELETE.mockReset();
    success.mockReset();
  });

  it("renders empty state when no assignments exist", () => {
    wrap(
      <UserAssignments
        organizationId="o1"
        accountId="u1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        assignments={[]}
        roles={sampleRoles}
        locations={sampleLocations}
        orgUnits={sampleOrgUnits}
        canAssign={true}
      />,
    );
    expect(screen.getByText(/No roles assigned/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Assign role" })).toBeTruthy();
  });

  it("renders assignments with role name, scope, and grant date", () => {
    wrap(
      <UserAssignments
        organizationId="o1"
        accountId="u1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        assignments={[sampleAssignment]}
        roles={sampleRoles}
        locations={sampleLocations}
        orgUnits={sampleOrgUnits}
        canAssign={true}
      />,
    );
    expect(screen.getByText("Cashier")).toBeTruthy();
    expect(screen.getByText("Location")).toBeTruthy();
    expect(screen.getByText("Dhaka shop")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Revoke role" })).toBeTruthy();
  });

  it("revoking assignment prompts confirm dialog and executes DELETE", async () => {
    DELETE.mockResolvedValue(reply(204, {}));
    wrap(
      <UserAssignments
        organizationId="o1"
        accountId="u1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        assignments={[sampleAssignment]}
        roles={sampleRoles}
        locations={sampleLocations}
        orgUnits={sampleOrgUnits}
        canAssign={true}
      />,
    );

    fireEvent.click(screen.getByRole("button", { name: "Revoke role" }));
    expect(await screen.findByText("Revoke Cashier?")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Revoke role" }));
    await waitFor(() => expect(DELETE).toHaveBeenCalled());
    const [path, init] = DELETE.mock.calls[0]!;
    expect(path).toBe("/api/v1/users/{accountId}/roles/{assignmentId}");
    expect(init.params.path).toEqual({ accountId: "u1", assignmentId: "asgn-1" });
    expect(success).toHaveBeenCalledWith("Role assignment revoked");
  });
});

describe("AssignRoleForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    success.mockReset();
  });

  it("assigns role at location scope", async () => {
    POST.mockResolvedValue(reply(200, { id: "asgn-2" }));
    const onDone = vi.fn();
    wrap(
      <AssignRoleForm
        organizationId="o1"
        accountId="u1"
        roles={sampleRoles}
        locations={sampleLocations}
        orgUnits={sampleOrgUnits}
        onDone={onDone}
      />,
    );

    fireEvent.change(screen.getByLabelText(/^Role/), { target: { value: "role-1" } });
    fireEvent.change(screen.getByLabelText(/^Scope type/), { target: { value: "LOCATION" } });

    // Target location selector appears
    const locationSelect = await screen.findByLabelText(/^Target location/);
    fireEvent.change(locationSelect, { target: { value: "loc-1" } });

    fireEvent.click(screen.getByRole("button", { name: "Assign role" }));

    await waitFor(() => expect(POST).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/users/{accountId}/roles");
    expect(init.params.path).toEqual({ accountId: "u1" });
    expect(init.body).toEqual({
      roleId: "role-1",
      scopeType: "LOCATION",
      scopeId: "loc-1",
    });
    expect(success).toHaveBeenCalledWith("Role assigned");
    expect(onDone).toHaveBeenCalled();
  });
});
