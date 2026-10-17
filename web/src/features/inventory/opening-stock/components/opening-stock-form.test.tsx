import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { fakeProductsGet } from "@test/fake-products";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { OpeningStockForm } from "./opening-stock-form.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn(), message: vi.fn() },
}));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      POST: (...a: unknown[]) => POST(...a),
      GET: (...a: unknown[]) =>
        fakeProductsGet(a[0], a[1]) ??
        Promise.resolve({
          data: { items: [], nextCursor: null },
          response: new Response(null, { status: 200 }),
        }),
    },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const wrap = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <OpeningStockForm
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        currency="BDT"
        places={[{ id: "shop", label: "Gulshan shop (GUL)" }]}
        units={[
          { id: "u-l", code: "L" },
          { id: "u-kg", code: "kg" },
        ]}
      />
    </QueryClientProvider>,
  );
const row = (n: number) => screen.getByRole("group", { name: `Product ${n}` });
async function fill(n: number, code: string, quantity: string, cost: string) {
  const box = within(row(n)).getByRole("combobox", { name: "Product" }) as HTMLInputElement;
  fireEvent.change(box, { target: { value: code } });
  fireEvent.blur(box);
  await waitFor(() => expect(box.value).toMatch(/ — /));
  fireEvent.change(within(row(n)).getByLabelText("Quantity"), { target: { value: quantity } });
  fireEvent.change(within(row(n)).getByLabelText("Unit cost"), { target: { value: cost } });
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("OpeningStockForm", () => {
  it("shows the value the books will start with, exact, as rows are filled", async () => {
    wrap();
    await fill(1, "MILK-1L", "10", "40");
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    await fill(2, "SALT-1", "3", "0.1");
    expect(screen.getByText(/The books will start with/).parentElement?.textContent).toContain("400.30");
  });

  it("writes one stock-in adjustment per row, in order, each with its own key from one press, then says so", async () => {
    POST.mockResolvedValue(ok({ id: "m" }));
    wrap();
    await fill(1, "MILK-1L", "10", "40");
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    await fill(2, "SALT-1", "3", "5");
    fireEvent.click(screen.getByRole("button", { name: "Record opening stock" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(2));
    const bodies = POST.mock.calls.map((c) => c[1].body);
    expect(bodies.map((b) => [b.productId, b.quantity, b.unitCost, b.reasonCode])).toEqual([
      ["p-1", "10.000000", "40.0000", "OPENING_BALANCE"],
      ["p-3", "3.000000", "5.0000", "OPENING_BALANCE"],
    ]);
    const keys = POST.mock.calls.map((c) => c[1].params.header["Idempotency-Key"]);
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}-0$/);
    expect(keys[1]).toBe(keys[0].replace(/-0$/, "-1"));
    expect(await screen.findByText("Opening stock recorded")).toBeTruthy();
    expect(screen.getByRole("link", { name: "See the trial balance" })).toBeTruthy();
  });

  it("a failing row stops the run; the rows before it stay marked recorded and are not sent again on the next press", async () => {
    POST.mockResolvedValueOnce(ok({ id: "m1" }))
      .mockResolvedValueOnce(
        refused(409, { code: "ACCOUNTING.PERIOD_CLOSED", message: "x", correlationId: "c" }),
      )
      .mockResolvedValue(ok({ id: "m" }));
    wrap();
    await fill(1, "MILK-1L", "10", "40");
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    await fill(2, "SALT-1", "3", "5");
    fireEvent.click(screen.getByRole("button", { name: "Record opening stock" }));
    expect(await screen.findByText(/falls in a closed accounting period/)).toBeTruthy();
    expect(within(row(1)).getByText("Recorded")).toBeTruthy();
    expect(refresh).toHaveBeenCalled(); // the first row is real: the page is redrawn
    expect(document.querySelector<HTMLSelectElement>("select[name=locationId]")?.hidden).toBe(true); // the place cannot change under a half-done sheet
    fireEvent.click(screen.getByRole("button", { name: "Record the rest" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(3));
    expect(POST.mock.calls[2]![1].body.productId).toBe("p-3"); // only the row that was left
  });

  it("nothing is sent while a cost is missing, and the field says why", async () => {
    wrap();
    await fill(1, "MILK-1L", "10", "");
    fireEvent.click(screen.getByRole("button", { name: "Record opening stock" }));
    expect(await screen.findByText(/Enter what one unit cost/)).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });
});
