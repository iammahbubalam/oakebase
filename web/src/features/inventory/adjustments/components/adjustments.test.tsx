import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { fakeProductsGet } from "@test/fake-products";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { StockLocation } from "../../locations/mappers";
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
      GET: (...a: unknown[]) =>
        fakeProductsGet(a[0], a[1]) ??
        Promise.resolve({ data: { items: [] }, response: new Response(null, { status: 200 }) }),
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

const units = [
  { id: "u-l", code: "L" },
  { id: "u-kg", code: "kg" },
];

/** Type a product code and move on: the form must hold the product that text names (found by the server). */
async function pickProduct(code: string) {
  const box = screen.getByLabelText(/^Product/) as HTMLInputElement;
  fireEvent.change(box, { target: { value: code } });
  fireEvent.blur(box);
  await waitFor(() => expect(box.value).toMatch(/ — /));
}

const twoPlaces = [
  { id: "cold", label: "Cold room (COLD)", disabledReason: "isn't set up to hold stock" },
  { id: "wh-1", label: "Main Warehouse (WH-MAIN)" },
];

describe("AdjustmentForm — two keys and the date", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
  });

  const fill = async () => {
    await pickProduct("SALT-1");
    fireEvent.change(screen.getByLabelText(/^Quantity/), { target: { value: "5" } });
    fireEvent.click(screen.getByRole("button", { name: "Record adjustment" }));
  };

  it("a place not set up to hold stock is listed disabled with the reason, and the first usable place is chosen", () => {
    wrap(
      <AdjustmentForm
        organizationId="o1"
        orgSlug="demo"
        timeZone="UTC"
        locations={twoPlaces}
        units={units}
      />,
    );
    const select = screen.getByLabelText(/^Place/) as HTMLSelectElement;
    const cold = Array.from(select.options).find((o) => o.value === "cold")!;
    expect(cold.disabled).toBe(true);
    expect(cold.textContent).toContain("isn't set up to hold stock");
    expect(select.value).toBe("wh-1");
  });

  it.each([
    ["COMMON.DATE_TOO_FAR_AHEAD", 422, /too far ahead/],
    ["ACCOUNTING.PERIOD_CLOSED", 422, /closed accounting period/],
    ["ACCOUNTING.NO_PERIOD_FOR_DATE", 422, /No fiscal year covers that date/],
  ])("%s lands on the date field, not in a banner, and the typed values stay", async (code, status, text) => {
    POST.mockResolvedValue(reply(status, { code, message: "x", correlationId: "c" }));
    wrap(
      <AdjustmentForm
        organizationId="o1"
        orgSlug="demo"
        timeZone="UTC"
        locations={twoPlaces}
        units={units}
      />,
    );
    await fill();
    expect(await screen.findByText(text)).toBeTruthy();
    expect((screen.getByLabelText(/^Quantity/) as HTMLInputElement).value).toBe("5");
  });

  it("a place that cannot hold stock (a stale page) is refused on the place field", async () => {
    POST.mockResolvedValue(
      reply(409, { code: "INVENTORY.LOCATION_CANNOT_HOLD_STOCK", message: "x", correlationId: "c" }),
    );
    wrap(
      <AdjustmentForm
        organizationId="o1"
        orgSlug="demo"
        timeZone="UTC"
        locations={twoPlaces}
        units={units}
      />,
    );
    await fill();
    expect(await screen.findByText(/not set up to hold stock\. Choose another/)).toBeTruthy();
  });
});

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
        units={units}
      />,
    );

    await pickProduct("SALT-1"); // nothing is pre-selected
    fireEvent.change(screen.getByLabelText(/^Quantity/), { target: { value: "25" } });
    fireEvent.change(screen.getByLabelText(/^Unit cost/), { target: { value: "120.50" } });
    fireEvent.click(screen.getByRole("button", { name: "Record adjustment" }));

    await waitFor(() => expect(POST).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/inventory/adjustments");
    expect(init.body.locationId).toBe("wh-1");
    expect(init.body.productId).toBe("p-3");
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
        units={units}
      />,
    );

    await pickProduct("SALT-1");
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
