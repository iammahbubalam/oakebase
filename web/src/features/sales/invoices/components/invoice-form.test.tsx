import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { InvoiceableDelivery } from "../mappers";
import { SalesInvoiceForm } from "./invoice-form.client";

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

const delivery: InvoiceableDelivery = {
  id: "dl-1",
  deliveryNo: "DLV-000004",
  customerId: "c-1",
  customerName: "Banani Mini Mart",
  branchId: "b-1",
  warehouseId: "wh-1",
  warehouseCode: "WH-A",
  occurredAt: "2026-10-09T08:00:00Z",
  isReversal: false,
  invoiceStatus: "NOT_INVOICED" as const,
  lines: [
    {
      id: "x-1",
      productCode: "MILK",
      productName: "Milk 1 L",
      uomCode: "L",
      quantity: "6.000000",
      delivered: "6.000000",
      unitPrice: "70.0000",
    },
    {
      id: "x-2",
      productCode: "GHEE",
      productName: "Ghee 500 g",
      uomCode: "pcs",
      quantity: "3.000000",
      delivered: "3.000000",
      unitPrice: "950.0000",
    },
  ],
};
const renderForm = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <SalesInvoiceForm
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        currency="BDT"
        delivery={delivery}
      />
    </QueryClientProvider>,
  );
const row = (name: string) => screen.getByRole("group", { name });

describe("SalesInvoiceForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("is pre-filled from the delivery with the order's prices and an exact total", () => {
    const { container } = renderForm();
    expect((within(row("Milk 1 L")).getByLabelText("Quantity billed") as HTMLInputElement).value).toBe("6");
    expect((within(row("Ghee 500 g")).getByLabelText("Unit price") as HTMLInputElement).value).toBe("950");
    const amounts = [...container.querySelectorAll("data")].map((el) => el.getAttribute("value"));
    expect(amounts.at(-1)).toBe("3270.0000"); // 6 × 70 + 3 × 950
  });

  it("saves in one click with customer and branch from the delivery and an Idempotency-Key, then opens the invoice", async () => {
    POST.mockResolvedValue(ok({ id: "si-1" }));
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/sales-invoices");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({ organizationId: "org-1", customerId: "c-1", branchId: "b-1" });
    expect(init.body.lines).toEqual([
      // The order's prices are unchanged, so they are not sent: the backend bills the exact quote.
      { deliveryLineId: "x-1", quantity: "6.000000" },
      { deliveryLineId: "x-2", quantity: "3.000000" },
    ]);
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/sales/invoices/si-1"));
  });

  it("an empty row is not billed; billing more than delivered is blocked on that row", async () => {
    POST.mockResolvedValue(ok({ id: "si-2" }));
    renderForm();
    fireEvent.change(within(row("Ghee 500 g")).getByLabelText("Quantity billed"), { target: { value: "" } });
    fireEvent.change(within(row("Milk 1 L")).getByLabelText("Quantity billed"), { target: { value: "6.5" } });
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));
    expect(await screen.findByText("Only 6 is still unbilled.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
    fireEvent.change(within(row("Milk 1 L")).getByLabelText("Quantity billed"), { target: { value: "4" } });
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body.lines).toEqual([
      { deliveryLineId: "x-1", quantity: "4.000000" },
    ]);
  });

  it("a price the user changed is sent", async () => {
    POST.mockResolvedValue(ok({ id: "si-3" }));
    renderForm();
    fireEvent.change(within(row("Milk 1 L")).getByLabelText("Unit price"), { target: { value: "65" } });
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body.lines[0]).toEqual({
      deliveryLineId: "x-1",
      quantity: "6.000000",
      unitPrice: "65.0000",
    });
  });

  it("an already invoiced delivery is explained on the lines and the typed values stay", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "SALES.DELIVERY_ALREADY_INVOICED", message: "x", correlationId: "c-3" }),
    );
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record invoice" }));
    expect(await screen.findByText("This delivery has already been invoiced.")).toBeTruthy();
    expect(push).not.toHaveBeenCalled();
    expect((within(row("Milk 1 L")).getByLabelText("Quantity billed") as HTMLInputElement).value).toBe("6");
  });
});
