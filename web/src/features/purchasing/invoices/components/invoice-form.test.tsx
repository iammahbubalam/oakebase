import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { InvoiceableReceipt } from "../mappers";
import { InvoiceForm } from "./invoice-form.client";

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

const receipt: InvoiceableReceipt = {
  id: "grn-1",
  grnNo: "GRN-000002",
  supplierId: "s-1",
  supplierName: "Sylhet Tea Estates",
  branchId: "b-1",
  warehouseCode: "WH-A",
  occurredAt: "2026-10-09T08:00:00Z",
  isReversal: false,
  invoiceStatus: "NOT_INVOICED" as const,
  lines: [
    {
      id: "g-1",
      productCode: "TEA",
      productName: "Tea 250 g",
      uomCode: "pack",
      quantity: "10.000000",
      received: "10.000000",
      unitCost: "50.0000",
    },
    {
      id: "g-2",
      productCode: "RICE",
      productName: "Rice 5 kg",
      uomCode: "bag",
      quantity: "4.000000",
      received: "4.000000",
      unitCost: "120.0000",
    },
  ],
};
const row = (name: string) => screen.getByRole("group", { name });

function renderForm() {
  return render(
    <QueryClientProvider client={testQueryClient()}>
      <InvoiceForm
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        currency="BDT"
        receipt={receipt}
      />
    </QueryClientProvider>,
  );
}

describe("InvoiceForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("is pre-filled from the receipt and shows the exact invoice total", () => {
    const { container } = renderForm();
    expect((within(row("Tea 250 g")).getByLabelText("Quantity billed") as HTMLInputElement).value).toBe("10");
    expect((within(row("Rice 5 kg")).getByLabelText("Unit cost") as HTMLInputElement).value).toBe("120");
    const amounts = [...container.querySelectorAll("data")].map((el) => el.getAttribute("value"));
    expect(amounts.at(-1)).toBe("980.0000"); // 10 × 50 + 4 × 120
  });

  it("will not save without the supplier's invoice number", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));
    expect(await screen.findByText("Enter the number printed on the supplier's invoice.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("saves with supplier and branch from the receipt, only billed rows, an Idempotency-Key — then opens the invoice", async () => {
    POST.mockResolvedValue(ok({ id: "inv-1" }));
    renderForm();
    fireEvent.change(screen.getByLabelText(/^Supplier's invoice number/), { target: { value: "DRT-2291" } });
    fireEvent.change(within(row("Rice 5 kg")).getByLabelText("Quantity billed"), { target: { value: "" } });
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));

    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/supplier-invoices");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      branchId: "b-1",
      supplierId: "s-1",
      supplierInvoiceNo: "DRT-2291",
      lines: [{ goodsReceiptLineId: "g-1", quantity: "10.000000", unitCost: "50.0000" }],
    });
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/purchasing/invoices/inv-1"));
  });

  it("blocks billing more than is still unbilled, on that row", async () => {
    renderForm();
    fireEvent.change(screen.getByLabelText(/^Supplier's invoice number/), { target: { value: "X-1" } });
    fireEvent.change(within(row("Tea 250 g")).getByLabelText("Quantity billed"), {
      target: { value: "10.5" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));
    expect(await screen.findByText("Only 10 is still unbilled.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("a duplicate invoice number from the backend lands on that field and keeps the typed values", async () => {
    POST.mockResolvedValue(
      refused(409, {
        code: "PURCHASING.DUPLICATE_SUPPLIER_INVOICE_NO",
        message: "dup",
        correlationId: "c-1",
      }),
    );
    renderForm();
    fireEvent.change(screen.getByLabelText(/^Supplier's invoice number/), { target: { value: "DRT-2291" } });
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));
    expect(await screen.findByText(/already has an invoice recorded under that number/)).toBeTruthy();
    expect((screen.getByLabelText(/^Supplier's invoice number/) as HTMLInputElement).value).toBe("DRT-2291");
    expect(push).not.toHaveBeenCalled();
  });
});
