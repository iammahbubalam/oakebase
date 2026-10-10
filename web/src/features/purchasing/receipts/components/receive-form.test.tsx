import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { ReceivableLine } from "../mappers";
import { ReceiveForm } from "./receive-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a), GET: vi.fn() }, unwrap: dataOrThrow };
});

const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const line = (over: Partial<ReceivableLine>): ReceivableLine => ({
  id: "l-1",
  productId: "p-1",
  productCode: "TEA-250",
  productName: "Tea 250 g",
  uomId: "u-pack",
  uomCode: "pack",
  ordered: "10.000000",
  received: "4.000000",
  remaining: "6.000000",
  unitCost: "50.0000",
  batchTracked: false,
  ...over,
});
const lines = [
  line({}),
  line({
    id: "l-2",
    productId: "p-2",
    productCode: "MILK",
    productName: "Milk",
    uomId: "u-l",
    uomCode: "L",
    ordered: "20.000000",
    received: "0.000000",
    remaining: "20.000000",
    unitCost: "70.0000",
    batchTracked: true,
  }),
];

function renderForm(warehouses = [{ id: "wh-1", code: "WH-A", name: "Main store" }]) {
  return render(
    <QueryClientProvider client={testQueryClient()}>
      <ReceiveForm
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        currency="BDT"
        order={{ id: "po-1", poNo: "PO-000007", supplierName: "Sylhet Tea Estates" }}
        lines={lines}
        warehouses={warehouses}
      />
    </QueryClientProvider>,
  );
}
const row = (name: string) => screen.getByRole("group", { name });

describe("ReceiveForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("is pre-filled with everything still open and the only warehouse chosen", () => {
    renderForm();
    expect((within(row("Tea 250 g")).getByLabelText("Receiving now") as HTMLInputElement).value).toBe("6");
    expect((within(row("Milk")).getByLabelText("Receiving now") as HTMLInputElement).value).toBe("20");
    expect((screen.getByLabelText(/^Warehouse/) as HTMLSelectElement).value).toBe("wh-1");
  });

  it("batch fields appear only for a batch-tracked product", () => {
    renderForm();
    expect(within(row("Milk")).getByLabelText("Batch number")).toBeTruthy();
    expect(within(row("Tea 250 g")).queryByLabelText("Batch number")).toBeNull();
  });

  it("the whole delivery arriving is one click: sends every open line, at full scale, with an Idempotency-Key", async () => {
    POST.mockResolvedValue(ok({ id: "grn-1" }));
    renderForm();
    fireEvent.change(within(row("Milk")).getByLabelText("Batch number"), { target: { value: "M-100" } });
    fireEvent.click(screen.getByRole("button", { name: "Receive goods" }));

    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/goods-receipts");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body.purchaseOrderId).toBe("po-1");
    expect(init.body.warehouseId).toBe("wh-1");
    expect(init.body.lines).toEqual([
      { purchaseOrderLineId: "l-1", uomId: "u-pack", quantity: "6.000000", unitCost: "50.0000" },
      {
        purchaseOrderLineId: "l-2",
        uomId: "u-l",
        quantity: "20.000000",
        unitCost: "70.0000",
        batchNo: "M-100",
      },
    ]);
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/purchasing/receipts/grn-1"));
  });

  it("a short delivery: lower one line, clear another — only what arrived is sent", async () => {
    POST.mockResolvedValue(ok({ id: "grn-2" }));
    renderForm();
    fireEvent.change(within(row("Tea 250 g")).getByLabelText("Receiving now"), { target: { value: "2.5" } });
    fireEvent.change(within(row("Milk")).getByLabelText("Receiving now"), { target: { value: "" } });
    fireEvent.click(screen.getByRole("button", { name: "Receive goods" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body.lines).toEqual([
      { purchaseOrderLineId: "l-1", uomId: "u-pack", quantity: "2.500000", unitCost: "50.0000" },
    ]);
  });

  it("blocks receiving more than is open, on that line, and sends nothing", async () => {
    renderForm();
    fireEvent.change(within(row("Tea 250 g")).getByLabelText("Receiving now"), { target: { value: "6.5" } });
    fireEvent.click(screen.getByRole("button", { name: "Receive goods" }));
    expect(await screen.findByText("Only 6 still to receive.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("Clear quantities then Receive everything open restores the quick fill; nothing to receive is refused", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Clear quantities" }));
    fireEvent.click(screen.getByRole("button", { name: "Receive goods" }));
    expect(await screen.findByText("Enter a quantity for at least one line.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Receive everything open" }));
    expect((within(row("Milk")).getByLabelText("Receiving now") as HTMLInputElement).value).toBe("20");
  });

  it("a warehouse must be chosen when there is more than one", async () => {
    renderForm([
      { id: "wh-1", code: "WH-A", name: "Main store" },
      { id: "wh-2", code: "WH-B", name: "Cold store" },
    ]);
    fireEvent.click(screen.getByRole("button", { name: "Receive goods" }));
    expect(await screen.findByText("Choose the warehouse the goods arrive in.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("an over-receipt the backend still refuses is shown and the typed quantities stay", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "PURCHASING.OVER_RECEIPT", message: "over", correlationId: "c-9" }),
    );
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Receive goods" }));
    expect(await screen.findByText(/more than was ordered/i)).toBeTruthy();
    expect(push).not.toHaveBeenCalled();
    expect((within(row("Tea 250 g")).getByLabelText("Receiving now") as HTMLInputElement).value).toBe("6");
  });
});
