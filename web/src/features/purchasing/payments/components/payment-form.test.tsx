import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { PayableDocument } from "../mappers";
import { PaymentForm } from "./payment-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a), GET: vi.fn() }, unwrap: dataOrThrow };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const document: PayableDocument = {
  type: "SUPPLIER_INVOICE",
  id: "inv-1",
  number: "INV-000001",
  supplierId: "s-1",
  supplierName: "Dinajpur Rice Traders",
  branchId: "b-1",
  occurredAt: "2026-10-01T08:00:00Z",
  outstanding: "1250.5000",
};

function renderForm() {
  return render(
    <QueryClientProvider client={testQueryClient()}>
      <PaymentForm
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        currency="BDT"
        document={document}
      />
    </QueryClientProvider>,
  );
}
const amount = () => screen.getByLabelText(/^Amount paid/) as HTMLInputElement;

describe("PaymentForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("starts with the whole outstanding balance and says what is owed", () => {
    renderForm();
    expect(amount().value).toBe("1250.5");
    expect(screen.getByText(/Dinajpur Rice Traders/)).toBeTruthy();
  });

  it("paying in full is one click: sends the document, its supplier and branch, full scale, an Idempotency-Key", async () => {
    POST.mockResolvedValue(ok({ id: "pay-1" }));
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record payment" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/supplier-payments");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      branchId: "b-1",
      supplierId: "s-1",
      paidDocumentType: "SUPPLIER_INVOICE",
      paidDocumentId: "inv-1",
      amount: "1250.5000",
      paymentMethod: "BANK_TRANSFER",
    });
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/purchasing/payments/pay-1"));
  });

  it("a part payment, and Pay in full restores the balance", () => {
    renderForm();
    fireEvent.change(amount(), { target: { value: "400" } });
    expect(amount().value).toBe("400");
    fireEvent.click(screen.getByRole("button", { name: "Pay in full" }));
    expect(amount().value).toBe("1250.5");
  });

  it("refuses more than is owed, and zero, and sends nothing", async () => {
    renderForm();
    fireEvent.change(amount(), { target: { value: "1250.51" } });
    fireEvent.click(screen.getByRole("button", { name: "Record payment" }));
    expect(await screen.findByText("At most 1250.5 is still owed.")).toBeTruthy();
    fireEvent.change(amount(), { target: { value: "0" } });
    fireEvent.click(screen.getByRole("button", { name: "Record payment" }));
    expect(await screen.findByText("Enter an amount above 0 (up to 4 decimals).")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("a balance that changed meanwhile is explained on the amount and the input stays", async () => {
    POST.mockResolvedValue(
      refused(409, {
        code: "ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE",
        message: "x",
        correlationId: "c-2",
      }),
    );
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record payment" }));
    expect(await screen.findByText(/paid in the meantime/)).toBeTruthy();
    expect(amount().value).toBe("1250.5");
    expect(push).not.toHaveBeenCalled();
  });
});
