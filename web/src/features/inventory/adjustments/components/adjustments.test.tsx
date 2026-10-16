import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { StockLocation } from "../../locations/mappers";
import type { ProductAdjustmentOption } from "../mappers";
import { AdjustmentForm } from "./adjustment-form.client";

const push = vi.fn();
const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh, back: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() },
}));

const POST = vi.fn();

vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      GET: vi.fn().mockResolvedValue({ data: { items: [] } }),
      POST: (...a: unknown[]) => POST(...a),
      PUT: vi.fn(),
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

const sampleWarehouses: StockLocation[] = [
  {
    id: "wh-1",
    typeCode: "STORE",
    code: "WH-MAIN",
    name: "Main Warehouse",
    label: "Main Warehouse (WH-MAIN)",
  },
];

const sampleProducts: ProductAdjustmentOption[] = [
  { id: "prod-1", code: "P-100", name: "Organic Flour", unit: "kg", batchTracked: false },
  { id: "prod-2", code: "P-200", name: "Fresh Milk", unit: "L", batchTracked: true },
];

describe("AdjustmentForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    success.mockReset();
    push.mockReset();
  });

  it("submits stock in adjustment with positive quantity and unit cost", async () => {
    POST.mockResolvedValue(reply(201, { id: "mov-1" }));
    wrap(
      <AdjustmentForm
        organizationId="o1"
        orgSlug="demo"
        timeZone="UTC"
        locations={sampleWarehouses}
        products={sampleProducts}
      />,
    );

    fireEvent.change(screen.getByLabelText(/^Product/), { target: { value: "prod-1" } }); // nothing is pre-selected
    fireEvent.change(screen.getByLabelText(/^Quantity/), { target: { value: "25" } });
    fireEvent.change(screen.getByLabelText(/^Unit cost/), { target: { value: "120.50" } });
    fireEvent.click(screen.getByRole("button", { name: "Record adjustment" }));

    await waitFor(() => expect(POST).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/inventory/adjustments");
    expect(init.body.locationId).toBe("wh-1");
    expect(init.body.productId).toBe("prod-1");
    expect(init.body.quantity).toBe("25.000000");
    expect(init.body.unitCost).toBe("120.5000");
    expect(init.body.reasonCode).toBe("OPENING_BALANCE");
    expect(success).toHaveBeenCalledWith("Stock adjustment recorded");
  });

  it("submits stock out adjustment with negative quantity", async () => {
    POST.mockResolvedValue(reply(201, { id: "mov-2" }));
    wrap(
      <AdjustmentForm
        organizationId="o1"
        orgSlug="demo"
        timeZone="UTC"
        locations={sampleWarehouses}
        products={sampleProducts}
      />,
    );

    fireEvent.change(screen.getByLabelText(/^Product/), { target: { value: "prod-1" } });
    fireEvent.change(screen.getByLabelText(/^Adjustment direction/), { target: { value: "DECREASE" } });
    fireEvent.change(screen.getByLabelText(/^Quantity/), { target: { value: "8" } });
    fireEvent.change(screen.getByLabelText(/^Reason \(/), { target: { value: "DAMAGE" } });

    fireEvent.click(screen.getByRole("button", { name: "Record adjustment" }));

    await waitFor(() => expect(POST).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/inventory/adjustments");
    expect(init.body.quantity).toBe("-8.000000");
    expect(init.body.reasonCode).toBe("DAMAGE");
  });
});
