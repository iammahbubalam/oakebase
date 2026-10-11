import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PurchaseOrderForm } from "./order-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
const CONVERSIONS = vi.fn((): object[] => []);
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      POST: (...a: unknown[]) => POST(...a),
      // The unit choice reads the product's conversions: none here, so lines stay in the base unit.
      GET: () => Promise.resolve({ data: CONVERSIONS(), response: new Response(null, { status: 200 }) }),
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
  suppliers: [
    { id: "s-1", name: "Sylhet Tea Estates" },
    { id: "s-2", name: "Dinajpur Rice Traders" },
  ],
  branches: [{ id: "b-1", name: "Head office" }],
  units: [
    { id: "u-l", code: "L" },
    { id: "u-kg", code: "kg" },
    { id: "u-pack", code: "pack" },
    { id: "u-bag", code: "bag" },
  ],
  products: [
    { id: "p-1", code: "TEA-250", name: "Tea 250 g", unit: "pack", baseUomId: "u-pack" },
    { id: "p-2", code: "RICE-5", name: "Rice 5 kg", unit: "bag", baseUomId: "u-bag" },
  ],
};

function fillLine(index: number, product: string, quantity: string, cost: string) {
  const row = screen.getByRole("group", { name: `Line ${index + 1}` });
  fireEvent.change(within(row).getByRole("combobox", { name: "Product" }), { target: { value: product } });
  fireEvent.change(within(row).getByLabelText("Quantity"), { target: { value: quantity } });
  fireEvent.change(within(row).getByLabelText("Unit cost"), { target: { value: cost } });
}

function renderForm() {
  return render(
    <QueryClientProvider client={testQueryClient()}>
      <PurchaseOrderForm {...props} />
    </QueryClientProvider>,
  );
}

describe("PurchaseOrderForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("starts with one empty line and the only branch chosen", () => {
    renderForm();
    expect(screen.getAllByRole("group", { name: /^Line / })).toHaveLength(1);
    expect((screen.getByLabelText(/^Branch/) as HTMLSelectElement).value).toBe("b-1");
  });

  it("shows exact line and order totals while typing", () => {
    const { container } = renderForm();
    fillLine(0, "TEA-250", "3", "0.1");
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    fillLine(1, "RICE-5", "2", "10");
    // 3 × 0.1 is 0.30000000000000004 in floating point; here the line is 0.3000 and the order 20.3000.
    const amounts = [...container.querySelectorAll("data")].map((el) => el.getAttribute("value"));
    expect(amounts).toContain("0.3000");
    expect(amounts).toContain("20.0000");
    expect(amounts.at(-1)).toBe("20.3000");
  });

  it("saves the draft with each product's unit, full-scale numbers and an Idempotency-Key, then opens it", async () => {
    POST.mockResolvedValue(ok({ id: "po-9" }));
    renderForm();
    fireEvent.change(screen.getByRole("combobox", { name: /^Supplier/ }), {
      target: { value: "Sylhet Tea Estates" },
    });
    fillLine(0, "TEA-250", "10", "50.5");
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));

    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/purchase-orders");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      branchId: "b-1",
      supplierId: "s-1",
      lines: [{ productId: "p-1", uomId: "u-pack", quantity: "10.000000", unitCost: "50.5000" }],
    });
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/purchasing/orders/po-9"));
    expect(success).toHaveBeenCalled();
  });

  it("will not save without a supplier or a valid line, and says what is wrong where", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    expect(await screen.findByText("Choose the supplier.")).toBeTruthy();
    expect(screen.getByText("Choose a product.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("shows the backend's refusal on the right field and keeps what was typed", async () => {
    POST.mockResolvedValue(
      refused(409, {
        code: "PURCHASING.SUPPLIER_INACTIVE",
        message: "Supplier archived",
        correlationId: "c-1",
      }),
    );
    renderForm();
    fireEvent.change(screen.getByRole("combobox", { name: /^Supplier/ }), {
      target: { value: "Sylhet Tea Estates" },
    });
    fillLine(0, "TEA-250", "10", "50");
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));

    expect(await screen.findByText(/supplier is archived or no longer exists/i)).toBeTruthy();
    expect(push).not.toHaveBeenCalled();
    const row = screen.getByRole("group", { name: "Line 1" });
    expect((within(row).getByLabelText("Quantity") as HTMLInputElement).value).toBe("10");
  });

  it("a line can be removed but the last one cannot", () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    expect(screen.getAllByRole("group", { name: /^Line / })).toHaveLength(2);
    fireEvent.click(screen.getByRole("button", { name: "Remove line 2" }));
    expect(screen.getAllByRole("group", { name: /^Line / })).toHaveLength(1);
    expect((screen.getByRole("button", { name: "Remove line 1" }) as HTMLButtonElement).disabled).toBe(true);
  });

  it("a product bought by the bag: the unit is offered and the order is saved in the unit chosen", async () => {
    CONVERSIONS.mockReturnValue([
      { id: "c-1", productId: "p-2", fromUomId: "u-bag", toUomId: "u-bag", factor: "1" },
    ]);
    CONVERSIONS.mockReturnValue([
      { id: "c-1", productId: "p-1", fromUomId: "u-pack", toUomId: "u-kg", factor: "0.25" },
    ]);
    POST.mockResolvedValue(ok({ id: "po-9" }));
    renderForm();
    fireEvent.change(screen.getByRole("combobox", { name: /^Supplier/ }), {
      target: { value: "Sylhet Tea Estates" },
    });
    const row = screen.getByRole("group", { name: "Line 1" });
    fireEvent.change(within(row).getByRole("combobox", { name: "Product" }), {
      target: { value: "TEA-250" },
    });
    const unit = (await within(row).findByRole("combobox", { name: "Unit of line 1" })) as HTMLSelectElement;
    expect([...unit.options].map((o) => o.textContent)).toContain("kg");
    fireEvent.change(unit, { target: { value: "u-kg" } });
    fireEvent.change(within(row).getByLabelText("Quantity"), { target: { value: "5" } });
    fireEvent.change(within(row).getByLabelText("Unit cost"), { target: { value: "200" } });
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body.lines[0]).toMatchObject({
      uomId: "u-kg",
      quantity: "5.000000",
      unitCost: "200.0000",
    });
  });
});
