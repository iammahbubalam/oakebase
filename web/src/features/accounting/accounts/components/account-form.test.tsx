import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { AccountRow } from "../mappers";
import { AccountForm } from "./account-form.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { POST: (...a: unknown[]) => POST(...a), PUT: (...a: unknown[]) => PUT(...a) },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object, status = 200) => ({ data: body, response: new Response(null, { status }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const chart: AccountRow[] = [
  {
    id: "assets",
    code: "1000",
    name: "Assets",
    accountType: "ASSET",
    normalBalance: "DEBIT",
    parentId: null,
    postable: false,
    role: null,
    status: "ACTIVE",
    version: 1,
    depth: 0,
  },
  {
    id: "ar",
    code: "1200",
    name: "Receivables",
    accountType: "ASSET",
    normalBalance: "DEBIT",
    parentId: "assets",
    postable: true,
    role: "AR_CONTROL",
    status: "ACTIVE",
    version: 3,
    depth: 1,
  },
];

const renderForm = (account?: AccountRow) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <AccountForm organizationId="org-1" chart={chart} account={account} onDone={vi.fn()} />
    </QueryClientProvider>,
  );

describe("AccountForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("choosing a type suggests its usual normal balance, which can still be changed", () => {
    renderForm();
    fireEvent.change(screen.getByLabelText(/^Type/), { target: { value: "INCOME" } });
    expect((screen.getByLabelText(/^Normal balance/) as HTMLSelectElement).value).toBe("CREDIT");
    fireEvent.change(screen.getByLabelText(/^Normal balance/), { target: { value: "DEBIT" } });
    expect((screen.getByLabelText(/^Normal balance/) as HTMLSelectElement).value).toBe("DEBIT");
  });

  it("a role another account already holds is shown with that account and cannot be chosen", () => {
    renderForm();
    const option = screen.getByRole("option", {
      name: /Customers owe us \(receivables\) — used by 1200/,
    }) as HTMLOptionElement;
    expect(option.disabled).toBe(true);
    expect((screen.getByRole("option", { name: "Cash" }) as HTMLOptionElement).disabled).toBe(false);
  });

  it("when editing, the account's own role stays available, and its code, type and balance are shown not edited", () => {
    renderForm(chart[1]);
    expect(
      (screen.getByRole("option", { name: "Customers owe us (receivables)" }) as HTMLOptionElement).disabled,
    ).toBe(false);
    expect(screen.queryByLabelText(/^Type/)).toBeNull();
    expect(screen.getByText("1200")).toBeTruthy();
    expect(screen.getByText(/cannot be changed once an account exists/)).toBeTruthy();
  });

  it("an account cannot be offered as its own parent", () => {
    renderForm(chart[1]);
    const parents = screen.getAllByRole("option").map((o) => o.textContent);
    expect(parents.some((t) => t?.includes("1200 — Receivables") && !t.includes("used by"))).toBe(false);
    expect(parents.some((t) => t?.includes("1000 — Assets"))).toBe(true);
  });

  it("creates with an Idempotency-Key and the normalized code, sending no empty parent or role", async () => {
    POST.mockResolvedValue(ok({ id: "a-9", code: "1150" }, 201));
    renderForm();
    fireEvent.change(screen.getByLabelText(/^Code/), { target: { value: "1150" } });
    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: " Petty cash " } });
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/accounts");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toEqual({
      organizationId: "org-1",
      code: "1150",
      name: "Petty cash",
      accountType: "ASSET",
      normalBalance: "DEBIT",
      parentId: undefined,
      postable: true,
      role: undefined,
    });
    await waitFor(() => expect(success).toHaveBeenCalledWith("1150 created"));
  });

  it("a code already used is refused on the code field", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "ACCOUNTING.ACCOUNT_CODE_TAKEN", message: "x", correlationId: "c" }),
    );
    renderForm();
    fireEvent.change(screen.getByLabelText(/^Code/), { target: { value: "1200" } });
    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: "Dup" } });
    fireEvent.click(screen.getByRole("button", { name: "Create account" }));
    expect(await screen.findByText("Another account already uses this code.")).toBeTruthy();
  });

  it("editing sends the version shown as If-Match and only the editable fields", async () => {
    PUT.mockResolvedValue(ok({ id: "ar", code: "1200" }));
    renderForm(chart[1]);
    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: "Trade receivables" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/accounts/{id}");
    expect(init.params.header["If-Match"]).toBe('"3"');
    expect(init.body).toEqual({
      name: "Trade receivables",
      parentId: "assets",
      postable: true,
      role: "AR_CONTROL",
    });
  });
});
