import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { prefetchCursorList } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { rolesKeys } from "../keys";
import type { RoleDetail as Detail, RoleRow } from "../mappers";
import { RoleDetail } from "./role-detail";
import { RoleForm } from "./role-form.client";
import { RolesPage } from "./roles-page";

const push = vi.fn();
const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh, back: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() },
}));

const GET = vi.fn();
const POST = vi.fn();
const PUT = vi.fn();

vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      GET: (...a: unknown[]) => GET(...a),
      POST: (...a: unknown[]) => POST(...a),
      PUT: (...a: unknown[]) => PUT(...a),
      DELETE: vi.fn(),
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

const sampleRoleRow: RoleRow = {
  id: "role-1",
  code: "CASHIER",
  name: "Cashier",
  description: "Counter sales",
  systemRole: false,
  status: "ACTIVE",
  permissionCount: 2,
  version: 1,
};

const sampleRoleDetail: Detail = {
  id: "role-1",
  code: "CASHIER",
  name: "Cashier",
  description: "Counter sales",
  systemRole: false,
  status: "ACTIVE",
  permissions: ["SALES.READ", "SALES.SELL"],
  version: 1,
};

describe("RolesPage and RolesTable", () => {
  afterEach(() => {
    cleanup();
    GET.mockReset();
  });

  it("renders empty state when no roles exist", async () => {
    const state = await prefetched((client) =>
      prefetchCursorList(client, rolesKeys.list("o1"), async () => ({ items: [], nextCursor: null })),
    );
    wrap(<RolesPage organizationId="o1" orgSlug="demo" state={state} canManage={true} />);
    expect(screen.getByText(/No roles configured/)).toBeTruthy();
    expect(screen.getByRole("link", { name: "New role" })).toBeTruthy();
  });

  it("renders role list rows with code, name, permissions count, and status", async () => {
    const state = await prefetched((client) =>
      prefetchCursorList(client, rolesKeys.list("o1"), async () => ({
        items: [sampleRoleRow],
        nextCursor: null,
      })),
    );
    wrap(<RolesPage organizationId="o1" orgSlug="demo" state={state} canManage={true} />);
    expect(screen.getByText("CASHIER")).toBeTruthy();
    expect(screen.getByText("Cashier")).toBeTruthy();
    expect(screen.getByText("Counter sales")).toBeTruthy();
    expect(screen.getByText("2")).toBeTruthy();
  });
});

describe("RoleForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    PUT.mockReset();
    success.mockReset();
    push.mockReset();
  });

  it("creates a new role with selected permissions", async () => {
    POST.mockResolvedValue(reply(201, { id: "role-2", code: "MANAGER" }));
    wrap(<RoleForm organizationId="o1" orgSlug="demo" />);

    fireEvent.change(screen.getByLabelText(/^Role code/), { target: { value: "manager" } });
    fireEvent.change(screen.getByLabelText(/^Role name/), { target: { value: "Store Manager" } });
    fireEvent.change(screen.getByLabelText(/^Description/), { target: { value: "Branch manager role" } });

    // Select a permission checkbox
    const salesCheckbox = screen.getByLabelText(/View sales/i);
    fireEvent.click(salesCheckbox);

    fireEvent.click(screen.getByRole("button", { name: "Create role" }));

    await waitFor(() => expect(POST).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/roles");
    expect(init.params.query).toEqual({ organizationId: "o1" });
    expect(init.body.code).toBe("MANAGER");
    expect(init.body.name).toBe("Store Manager");
    expect(init.body.permissions).toContain("SALES.READ");
    expect(success).toHaveBeenCalledWith("Role created");
  });

  it("a role with no permission is refused with the reason, not a generic error, and nothing is sent", async () => {
    wrap(<RoleForm organizationId="o1" orgSlug="demo" />);
    fireEvent.change(screen.getByLabelText(/^Role code/), { target: { value: "manager" } });
    fireEvent.change(screen.getByLabelText(/^Role name/), { target: { value: "Store Manager" } });
    fireEvent.click(screen.getByRole("button", { name: "Create role" }));

    expect(await screen.findByText("Select at least one permission.")).toBeTruthy();
    expect(screen.queryByText("Something went wrong.")).toBeNull();
    expect(POST).not.toHaveBeenCalled();
  });

  it("updates an existing role with If-Match header", async () => {
    PUT.mockResolvedValue(reply(200, { id: "role-1", code: "CASHIER", version: 2 }));
    wrap(<RoleForm organizationId="o1" orgSlug="demo" initial={sampleRoleDetail} />);

    fireEvent.change(screen.getByLabelText(/^Role name/), { target: { value: "Lead Cashier" } });
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));

    await waitFor(() => expect(PUT).toHaveBeenCalled());
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/roles/{id}");
    expect(init.params.path).toEqual({ id: "role-1" });
    expect(init.params.header["If-Match"]).toBe('"1"');
    expect(init.body.name).toBe("Lead Cashier");
    expect(success).toHaveBeenCalledWith("Role saved");
  });
});

describe("RoleDetail", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
  });

  it("renders role details and granted permissions grouped by module", () => {
    wrap(<RoleDetail role={sampleRoleDetail} organizationId="o1" orgSlug="demo" canManage={true} />);
    expect(screen.getAllByText("CASHIER").length).toBeGreaterThan(0);
    expect(screen.getByRole("heading", { name: "Cashier" })).toBeTruthy();
    expect(screen.getByText("Sales")).toBeTruthy();
    expect(screen.getByText("View sales")).toBeTruthy();
    expect(screen.getByText("Create sales & deliver")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Edit" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Archive" })).toBeTruthy();
  });

  it("hides edit and archive for system roles", () => {
    const systemRole: Detail = { ...sampleRoleDetail, systemRole: true };
    wrap(<RoleDetail role={systemRole} organizationId="o1" orgSlug="demo" canManage={true} />);
    expect(
      screen.getByText("This is a system role. Built-in platform roles cannot be edited or archived."),
    ).toBeTruthy();
    expect(screen.queryByRole("link", { name: "Edit" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Archive" })).toBeNull();
  });
});

describe("RoleForm — what this person may grant (guide R2, R4)", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
  });

  it("offers only the permissions the person holds; whole modules they hold nothing in are not shown", () => {
    wrap(<RoleForm organizationId="o1" orgSlug="demo" grantable={new Set(["SALES.READ", "SALES.SELL"])} />);
    expect(screen.getByLabelText(/View sales/i)).toBeTruthy();
    expect(screen.queryByLabelText(/Adjust|adjustments/i)).toBeNull();
    expect(screen.queryByText("Accounting")).toBeNull();
    expect(screen.getByText("Sales")).toBeTruthy();
  });

  it("a super admin (grantable = all) sees every module", () => {
    wrap(<RoleForm organizationId="o1" orgSlug="demo" grantable={null} />);
    for (const heading of ["Sales", "Accounting", "Identity & Access"])
      expect(screen.getByText(heading)).toBeTruthy();
  });

  it("access-management permissions are refused in plain words when the server says so", async () => {
    POST.mockResolvedValue(
      reply(403, { code: "IDENTITY.PERMISSIONS_RESTRICTED", message: "x", correlationId: "c" }),
    );
    wrap(<RoleForm organizationId="o1" orgSlug="demo" />);
    fireEvent.change(screen.getByLabelText(/^Role code/), { target: { value: "boss" } });
    fireEvent.change(screen.getByLabelText(/^Role name/), { target: { value: "Boss" } });
    fireEvent.click(screen.getByLabelText(/View sales/i));
    fireEvent.click(screen.getByRole("button", { name: "Create role" }));
    expect(
      await screen.findByText("Only the system owner can give access-management permissions."),
    ).toBeTruthy();
  });
});
