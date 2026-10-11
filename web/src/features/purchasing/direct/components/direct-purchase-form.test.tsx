import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DirectPurchaseForm } from "./direct-purchase-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      POST: (...a: unknown[]) => POST(...a),
      // The unit choice reads the product's conversions: none here, so lines stay in the base unit.
      GET: () => Promise.resolve({ data: [], response: new Response(null, { status: 200 }) }),
    },
    unwrap: dataOrThrow,
  };
});

const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const props = {
  organizationId: "org-1",
  orgSlug: "demo",
  timeZone: "Asia/Dhaka",
  currency: "BDT",
  branches: [{ id: "b-1", name: "Head office" }],
  warehouses: [{ id: "w-1", name: "Main store" }],
  suppliers: [
    { id: "s-1", name: "Farmer Cart" },
    { id: "s-2", name: "Village Dairy" },
  ],
  units: [
    { id: "u-l", code: "L" },
    { id: "u-kg", code: "kg" },
    { id: "u-pack", code: "pack" },
    { id: "u-bag", code: "bag" },
  ],
  products: [
    { id: "p-1", code: "MILK-1L", name: "Raw milk", unit: "L", baseUomId: "u-l", batchTracked: true },
    { id: "p-2", code: "SALT-1", name: "Salt 1 kg", unit: "kg", baseUomId: "u-kg", batchTracked: false },
  ],
};

const row = (n: number) => screen.getByRole("group", { name: `Line ${n}` });
function fillLine(n: number, product: string, quantity: string, cost: string) {
  fireEvent.change(within(row(n)).getByRole("combobox", { name: "Product" }), { target: { value: product } });
  fireEvent.change(within(row(n)).getByLabelText("Quantity"), { target: { value: quantity } });
  fireEvent.change(within(row(n)).getByLabelText("Unit cost"), { target: { value: cost } });
}
const chooseSupplier = () =>
  fireEvent.change(screen.getByRole("combobox", { name: /^Supplier/ }), { target: { value: "Farmer Cart" } });
const renderForm = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <DirectPurchaseForm {...props} />
    </QueryClientProvider>,
  );

describe("DirectPurchaseForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("starts with one empty line; the only branch and warehouse are chosen for the user, and the cost is not pre-filled with 0", () => {
    renderForm();
    expect(screen.getAllByRole("group", { name: /^Line / })).toHaveLength(1);
    expect((screen.getByLabelText(/^Branch/) as HTMLSelectElement).value).toBe("b-1");
    expect((screen.getByLabelText(/^Receiving warehouse/) as HTMLSelectElement).value).toBe("w-1");
    expect((within(row(1)).getByLabelText("Unit cost") as HTMLInputElement).value).toBe("");
  });

  it("several branches or warehouses are left for the user to choose, not guessed", () => {
    render(
      <QueryClientProvider client={testQueryClient()}>
        <DirectPurchaseForm
          {...props}
          branches={[
            { id: "b-1", name: "Head office" },
            { id: "b-2", name: "Depot" },
          ]}
          warehouses={[
            { id: "w-1", name: "Main store" },
            { id: "w-2", name: "Cold room" },
          ]}
        />
      </QueryClientProvider>,
    );
    expect((screen.getByLabelText(/^Branch/) as HTMLSelectElement).value).toBe("");
    expect((screen.getByLabelText(/^Receiving warehouse/) as HTMLSelectElement).value).toBe("");
  });

  it("shows exact line and purchase totals while typing", () => {
    const { container } = renderForm();
    fillLine(1, "SALT-1", "3", "0.1");
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    fillLine(2, "MILK-1L", "2", "10");
    const amounts = [...container.querySelectorAll("data")].map((el) => el.getAttribute("value"));
    expect(amounts).toContain("0.3000"); // 3 × 0.1, exact
    expect(amounts.at(-1)).toBe("20.3000");
  });

  it("batch fields appear only for a batch-tracked product", () => {
    renderForm();
    fillLine(1, "SALT-1", "1", "5");
    expect(within(row(1)).queryByLabelText("Batch number")).toBeNull();
    fillLine(1, "MILK-1L", "1", "5");
    expect(within(row(1)).getByLabelText("Batch number")).toBeTruthy();
  });

  it("records with each product's unit, full-scale numbers, batch details only where tracked, and an Idempotency-Key", async () => {
    POST.mockResolvedValue(ok({ id: "dp-9" }));
    renderForm();
    chooseSupplier();
    fillLine(1, "MILK-1L", "20", "42.5");
    fireEvent.change(within(row(1)).getByLabelText("Batch number"), { target: { value: "LOT-77" } });
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    fillLine(2, "SALT-1", "4", "18");
    fireEvent.click(screen.getByRole("button", { name: "Record direct purchase" }));

    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/direct-purchases");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      branchId: "b-1",
      warehouseId: "w-1",
      supplierId: "s-1",
    });
    expect(init.body.lines).toEqual([
      {
        productId: "p-1",
        uomId: "u-l",
        quantity: "20.000000",
        unitCost: "42.5000",
        batchNo: "LOT-77",
        manufacturedOn: undefined,
        expiresOn: undefined,
      },
      {
        productId: "p-2",
        uomId: "u-kg",
        quantity: "4.000000",
        unitCost: "18.0000",
        batchNo: undefined,
        manufacturedOn: undefined,
        expiresOn: undefined,
      },
    ]);
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/purchasing/direct/dp-9"));
    expect(success).toHaveBeenCalled();
  });

  it("a batch number typed on a tracked product and abandoned by changing the product is never sent", async () => {
    POST.mockResolvedValue(ok({ id: "dp-9" }));
    renderForm();
    chooseSupplier();
    fillLine(1, "MILK-1L", "1", "5");
    fireEvent.change(within(row(1)).getByLabelText("Batch number"), { target: { value: "LOT-OLD" } });
    fillLine(1, "SALT-1", "1", "5");
    fireEvent.click(screen.getByRole("button", { name: "Record direct purchase" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body.lines[0].batchNo).toBeUndefined();
  });

  it("will not record without a supplier or a valid line, and says what is wrong where", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record direct purchase" }));
    expect(await screen.findByText("Choose the supplier.")).toBeTruthy();
    expect(screen.getByText("Choose a product.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("shows the backend's refusal on the right field and keeps what was typed", async () => {
    POST.mockResolvedValue(
      refused(409, {
        code: "PURCHASING.DIRECT_PURCHASE_REQUIRES_ACTIVE_SUPPLIER",
        message: "inactive",
        correlationId: "c-1",
      }),
    );
    renderForm();
    chooseSupplier();
    fillLine(1, "SALT-1", "10", "3");
    fireEvent.click(screen.getByRole("button", { name: "Record direct purchase" }));
    expect(await screen.findByText(/supplier is archived or no longer exists/i)).toBeTruthy();
    expect(push).not.toHaveBeenCalled();
    expect((within(row(1)).getByLabelText("Quantity") as HTMLInputElement).value).toBe("10");
  });

  it("a double click records once", async () => {
    let finish!: (value: unknown) => void;
    POST.mockReturnValue(new Promise((resolve) => (finish = resolve)));
    renderForm();
    chooseSupplier();
    fillLine(1, "SALT-1", "1", "3");
    const button = screen.getByRole("button", { name: "Record direct purchase" });
    fireEvent.click(button);
    fireEvent.click(button);
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    finish(ok({ id: "dp-1" }));
  });
});
