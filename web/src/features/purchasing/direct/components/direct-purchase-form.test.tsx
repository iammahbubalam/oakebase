import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { fakeProductsGet } from "@test/fake-products";
import { fakeSuppliersGet } from "@test/fake-suppliers";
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
      GET: (...a: unknown[]) =>
        fakeSuppliersGet(a[0], a[1]) ??
        fakeProductsGet(a[0], a[1]) ??
        Promise.resolve({ data: [], response: new Response(null, { status: 200 }) }),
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
  places: [{ id: "w-1", label: "Main store (MAIN)" }],
  units: [
    { id: "u-l", code: "L" },
    { id: "u-kg", code: "kg" },
    { id: "u-pack", code: "pack" },
    { id: "u-bag", code: "bag" },
  ],
};

const row = (n: number) => screen.getByRole("group", { name: `Line ${n}` });
async function fillLine(n: number, product: string, quantity: string, cost: string) {
  const box = within(row(n)).getByRole("combobox", { name: "Product" }) as HTMLInputElement;
  fireEvent.change(box, { target: { value: product } });
  fireEvent.blur(box);
  await waitFor(() => expect(box.value).toMatch(/ — /)); // the line holds the product the code names
  fireEvent.change(within(row(n)).getByLabelText("Quantity"), { target: { value: quantity } });
  fireEvent.change(within(row(n)).getByLabelText("Unit cost"), { target: { value: cost } });
}
/** Type the supplier's name and move on: the form must hold the supplier that text names (found by the server). */
async function chooseSupplier() {
  const box = screen.getByRole("combobox", { name: /^Supplier/ }) as HTMLInputElement;
  fireEvent.change(box, { target: { value: "Farmer Cart" } });
  fireEvent.blur(box);
  await waitFor(() => expect(box.value).toMatch(/\(.+\)$/));
}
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

  it("starts with one empty line; the only place is chosen for the user, and the cost is not pre-filled with 0", () => {
    renderForm();
    expect(screen.getAllByRole("group", { name: /^Line / })).toHaveLength(1);
    expect((screen.getByLabelText(/^Receive into/) as HTMLSelectElement).value).toBe("w-1");
    expect((within(row(1)).getByLabelText("Unit cost") as HTMLInputElement).value).toBe("");
  });

  it("several places are left for the user to choose, not guessed", () => {
    render(
      <QueryClientProvider client={testQueryClient()}>
        <DirectPurchaseForm
          {...props}
          places={[
            { id: "w-1", label: "Main store (MAIN)" },
            { id: "w-2", label: "Cold room (COLD)" },
          ]}
        />
      </QueryClientProvider>,
    );
    expect((screen.getByLabelText(/^Receive into/) as HTMLSelectElement).value).toBe("");
  });

  it("shows exact line and purchase totals while typing", async () => {
    const { container } = renderForm();
    await fillLine(1, "SALT-1", "3", "0.1");
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    await fillLine(2, "MILK-1L", "2", "10");
    const amounts = [...container.querySelectorAll("data")].map((el) => el.getAttribute("value"));
    expect(amounts).toContain("0.3000"); // 3 × 0.1, exact
    expect(amounts.at(-1)).toBe("20.3000");
  });

  it("batch fields appear only for a batch-tracked product", async () => {
    renderForm();
    await fillLine(1, "SALT-1", "1", "5");
    expect(within(row(1)).queryByLabelText("Batch number")).toBeNull();
    await fillLine(1, "MILK-1L", "1", "5");
    expect(within(row(1)).getByLabelText("Batch number")).toBeTruthy();
  });

  it("records with each product's unit, full-scale numbers, batch details only where tracked, and an Idempotency-Key", async () => {
    POST.mockResolvedValue(ok({ id: "dp-9" }));
    renderForm();
    await chooseSupplier();
    await fillLine(1, "MILK-1L", "20", "42.5");
    fireEvent.change(within(row(1)).getByLabelText("Batch number"), { target: { value: "LOT-77" } });
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    await fillLine(2, "SALT-1", "4", "18");
    fireEvent.click(screen.getByRole("button", { name: "Record direct purchase" }));

    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/direct-purchases");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      locationId: "w-1",
      supplierId: "s-3",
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
        productId: "p-3",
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
    await chooseSupplier();
    await fillLine(1, "MILK-1L", "1", "5");
    fireEvent.change(within(row(1)).getByLabelText("Batch number"), { target: { value: "LOT-OLD" } });
    await fillLine(1, "SALT-1", "1", "5");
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
        code: "PURCHASING.SUPPLIER_INACTIVE",
        message: "inactive",
        correlationId: "c-1",
      }),
    );
    renderForm();
    await chooseSupplier();
    await fillLine(1, "SALT-1", "10", "3");
    fireEvent.click(screen.getByRole("button", { name: "Record direct purchase" }));
    expect(await screen.findByText(/supplier is archived or no longer exists/i)).toBeTruthy();
    expect(push).not.toHaveBeenCalled();
    expect((within(row(1)).getByLabelText("Quantity") as HTMLInputElement).value).toBe("10");
  });

  it("a double click records once", async () => {
    let finish!: (value: unknown) => void;
    POST.mockReturnValue(new Promise((resolve) => (finish = resolve)));
    renderForm();
    await chooseSupplier();
    await fillLine(1, "SALT-1", "1", "3");
    const button = screen.getByRole("button", { name: "Record direct purchase" });
    fireEvent.click(button);
    fireEvent.click(button);
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    finish(ok({ id: "dp-1" }));
  });
});
