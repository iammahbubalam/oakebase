import { QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { testQueryClient } from "@test/query-client";
import type { SupplierDetail } from "../mappers";
import { SupplierForm } from "./supplier-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn(), back: vi.fn() }) }));
const POST = vi.fn();
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { POST: (...a: unknown[]) => POST(...a), PUT: (...a: unknown[]) => PUT(...a) },
    unwrap: dataOrThrow,
  };
});

const sampleSupplier: SupplierDetail = {
  id: "s1",
  code: "ACME",
  name: "Acme Corp",
  legalName: "Acme Corporation Ltd",
  supplierKind: "COMPANY",
  nationalId: null,
  bin: "123456789",
  tin: "987654321",
  tradeLicenseNo: "TR-1234",
  category: "Industrial",
  paymentTermsDays: 30,
  leadTimeDays: 7,
  preferred: true,
  preferredPaymentMethod: "BANK_TRANSFER",
  bankName: "City Bank",
  bankBranch: "Gulshan",
  bankAccountNumber: "1234567890",
  bankRoutingNumber: "987654321",
  mobileBankingProvider: null,
  mobileBankingNumber: null,
  website: "https://acme.example.com",
  notes: "Test notes",
  status: "ACTIVE",
  version: 3,
};

const fail = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });
const ok = (data: object) => ({ data, response: new Response(null, { status: 200 }) });

function renderForm(edit = false) {
  render(
    <QueryClientProvider client={testQueryClient()}>
      <SupplierForm organizationId="o1" orgSlug="demo" initial={edit ? sampleSupplier : undefined} />
    </QueryClientProvider>,
  );
}

const fill = (name: string, value: string) =>
  fireEvent.change(document.querySelector(`[name="${name}"]`)!, { target: { value } });

describe("SupplierForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    PUT.mockReset();
  });

  it("a duplicate code lands under Code, with focus there", async () => {
    POST.mockResolvedValue(
      fail(409, { code: "SUPPLIER.CODE_TAKEN", message: "supplier code ACME is already used" }),
    );
    renderForm();
    fill("code", "ACME");
    fill("name", "Acme");
    fireEvent.click(screen.getByRole("button", { name: "Create supplier" }));
    expect(
      await screen.findByText("Another supplier in this organization already uses this code."),
    ).toBeTruthy();
    expect(document.activeElement?.getAttribute("name")).toBe("code");
    expect(POST.mock.calls[0]?.[1].params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
  });

  it("a backend validation error names the field it is about", async () => {
    POST.mockResolvedValue(
      fail(400, {
        code: "COMMON.VALIDATION_FAILED",
        details: [{ field: "name", issue: "size must be between 1 and 200" }],
      }),
    );
    renderForm();
    fill("code", "ACME");
    fill("name", "A");
    fireEvent.click(screen.getByRole("button", { name: "Create supplier" }));
    expect(await screen.findByText("Size must be between 1 and 200.")).toBeTruthy();
  });

  it("disables Save while saving, then goes to the new supplier", async () => {
    let resolve: (v: unknown) => void = () => undefined;
    POST.mockReturnValue(new Promise((r) => (resolve = r)));
    renderForm();
    fill("code", "ACME");
    fill("name", "Acme");
    fireEvent.click(screen.getByRole("button", { name: "Create supplier" }));
    await waitFor(() => expect(screen.getByRole("button", { name: /Create supplier/ })).toBeDisabled());
    resolve(ok({ id: "new-supplier-id" }));
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/suppliers/new-supplier-id"));
  });

  it("edit: a 412 keeps the user's input and shows the stale banner; If-Match carries the version", async () => {
    PUT.mockResolvedValue(fail(412, { code: "COMMON.VERSION_CONFLICT" }));
    renderForm(true);
    fill("name", "Acme Corp Updated");
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
    expect((await screen.findByRole("alert")).textContent).toContain("Someone else changed this supplier");
    expect((document.querySelector('[name="name"]') as HTMLInputElement).value).toBe("Acme Corp Updated");
    expect(PUT.mock.calls[0]?.[1].params.header["If-Match"]).toBe('"3"');
  });

  it("the code is shown, not editable, when editing", () => {
    renderForm(true);
    expect(document.querySelector('[name="code"]')).toBeNull();
    expect(screen.getByText("ACME")).toBeTruthy();
    expect(ApiError).toBeDefined();
  });
});
