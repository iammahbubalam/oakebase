import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { UserRow } from "../mappers";
import { UserDetail } from "./user-detail";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn(), push: vi.fn(), back: vi.fn() }) }));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }));
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { GET: vi.fn(), POST: vi.fn(), PUT: vi.fn(), DELETE: vi.fn() }, unwrap: dataOrThrow };
});

const user: UserRow = {
  id: "u1",
  username: "jdoe",
  displayName: "Jane Doe",
  status: "ACTIVE",
  lockedUntil: null,
  lastLoginAt: null,
  manageable: true,
};

const assignment = {
  id: "a1",
  accountId: "u1",
  roleId: "r1",
  roleCode: "CASHIER",
  roleName: "Cashier",
  scopeType: "ORGANIZATION" as const,
  scopeId: "o1",
  scopeCode: "ACME",
  scopeName: "Acme Dairy",
  grantedBy: "admin-1",
  grantedAt: "2026-10-05T10:00:00Z",
};

function show(overrides: Partial<UserRow>) {
  render(
    <QueryClientProvider client={testQueryClient()}>
      <UserDetail
        user={{ ...user, ...overrides }}
        organizationId="o1"
        orgSlug="acme"
        timeZone="Asia/Dhaka"
        canManage
        canRevoke
        canAssign
        assignments={[assignment]}
        roles={[{ id: "r1", code: "CASHIER", name: "Cashier" }]}
        canOrganization
      />
    </QueryClientProvider>,
  );
}

describe("UserDetail - administering an account (rule R5)", () => {
  afterEach(cleanup);

  it("offers the account actions when the caller may administer it", () => {
    show({ manageable: true });

    expect(screen.getByRole("button", { name: /Reset password/ })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Revoke role" })).toBeTruthy();
    expect(screen.queryByText(/holds permissions you do not hold/)).toBeNull();
  });

  it("offers none of them - and says why - for an account that holds more than the caller", () => {
    show({ manageable: false });

    expect(screen.queryByRole("button", { name: /Reset password/ })).toBeNull();
    expect(screen.queryByRole("button", { name: "Revoke role" })).toBeNull();
    expect(screen.getByText(/holds permissions you do not hold/)).toBeTruthy();
    // The caller may still add a role (rule R5 is about administering, not about assigning within their own powers).
    expect(screen.getByRole("button", { name: "Assign role" })).toBeTruthy();
  });
});
