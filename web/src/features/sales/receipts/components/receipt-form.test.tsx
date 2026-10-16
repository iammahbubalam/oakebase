import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { ReceivableInvoice } from "../mappers";
import { CustomerReceiptForm } from "./receipt-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a) }, unwrap: dataOrThrow };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const invoice: ReceivableInvoice = {
  id: "si-1",
  invoiceNo: "SI-000001",
  customerId: "c-1",
  customerName: "Banani Mini Mart",
  locationId: "wh-1",
  occurredAt: "2026-10-01T08:00:00Z",
  outstanding: "682.0000",
};
const renderForm = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <CustomerReceiptForm
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        currency="BDT"
        invoice={invoice}
      />
    </QueryClientProvider>,
  );
const amount = () => screen.getByLabelText(/^Amount received/) as HTMLInputElement;

describe("CustomerReceiptForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("starts with the whole outstanding balance", () => {
    renderForm();
    expect(amount().value).toBe("682");
    expect(screen.getByText(/Banani Mini Mart/)).toBeTruthy();
  });

  it("receiving in full is one click: sends invoice, customer and place, full scale, an Idempotency-Key", async () => {
    POST.mockResolvedValue(ok({ id: "cr-1" }));
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record receipt" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/customer-receipts");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      locationId: "wh-1",
      customerId: "c-1",
      paidDocumentType: "SALES_INVOICE",
      paidDocumentId: "si-1",
      amount: "682.0000",
    });
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/sales/receipts/cr-1"));
  });

  it("a part payment, Receive in full restores the balance, more than owed is refused", async () => {
    renderForm();
    fireEvent.change(amount(), { target: { value: "100" } });
    fireEvent.click(screen.getByRole("button", { name: "Receive in full" }));
    expect(amount().value).toBe("682");
    fireEvent.change(amount(), { target: { value: "682.01" } });
    fireEvent.click(screen.getByRole("button", { name: "Record receipt" }));
    expect(await screen.findByText("At most 682 is still owed.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("a balance that changed meanwhile is explained on the amount and the input stays", async () => {
    POST.mockResolvedValue(
      refused(409, {
        code: "ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE",
        message: "x",
        correlationId: "c-4",
      }),
    );
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record receipt" }));
    expect(await screen.findByText(/paid in the meantime/)).toBeTruthy();
    expect(amount().value).toBe("682");
  });
});
