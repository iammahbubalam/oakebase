import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { fakeCustomersGet } from "@test/fake-customers";
import { fakeProductsGet } from "@test/fake-products";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SalesOrderForm } from "./order-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
const GET = vi.fn();
const CONVERSIONS = vi.fn((): object[] => []);
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      POST: (...a: unknown[]) => POST(...a),
      GET: (...a: unknown[]) =>
        fakeCustomersGet(a[0], a[1]) ??
        fakeProductsGet(a[0], a[1]) ??
        // The unit choice reads the product's conversions: none here, so lines stay in the base unit.
        (String(a[0]).includes("conversions")
          ? Promise.resolve({ data: CONVERSIONS(), response: new Response(null, { status: 200 }) })
          : GET(...a)),
    },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object, status = 200) => ({ data: body, response: new Response(null, { status }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const props = {
  organizationId: "org-1",
  orgSlug: "demo",
  timeZone: "Asia/Dhaka",
  currency: "BDT",
  places: [{ id: "wh-1", label: "Main store (WH-A)" }],
  units: [
    { id: "u-l", code: "L" },
    { id: "u-pcs", code: "pcs" },
    { id: "u-box", code: "box" },
  ],
};
const renderForm = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <SalesOrderForm {...props} />
    </QueryClientProvider>,
  );
const line = (n: number) => screen.getByRole("group", { name: `Line ${n}` });
const customerBox = () => screen.getByRole("combobox", { name: /^Customer/ });
/** Type what the counter types and move on: the form must hold the customer that text names (found by the server). */
async function pickCustomer(text: string) {
  fireEvent.change(customerBox(), { target: { value: text } });
  fireEvent.blur(customerBox());
  await waitFor(() => expect((customerBox() as HTMLInputElement).value).toMatch(/\(.+\)$/));
}
/** Type a product code and move on: the line must hold the product that text names (found by the server). */
async function pickProduct(n: number, text: string) {
  const box = within(line(n)).getByRole("combobox", { name: "Product" }) as HTMLInputElement;
  fireEvent.change(box, { target: { value: text } });
  fireEvent.blur(box);
  await waitFor(() => expect(box.value).toMatch(/ — /));
}
const price = (n: number) => within(line(n)).getByLabelText("Unit price") as HTMLInputElement;

describe("SalesOrderForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("a customer is found by a typed phone number", async () => {
    renderForm();
    await pickCustomer("01711000102");
    expect((customerBox() as HTMLInputElement).value).toBe("Banani Mini Mart (SHOP-1)");
  });

  it("choosing a product fills the price from the customer's own price and says so", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    expect(screen.getByText("Customer price")).toBeTruthy();
    const [path, init] = GET.mock.calls[0]!;
    expect(path).toBe("/api/v1/sales-prices/suggest");
    expect(init.params.query).toEqual({
      organizationId: "org-1",
      customerId: "c-1",
      productId: "p-1",
      uomId: "u-l",
    });
  });

  it("no price anywhere: says so and leaves the field for the user", async () => {
    GET.mockResolvedValue(
      refused(404, { code: "PRODUCT.PRICE_NOT_FOUND", message: "none", correlationId: "c" }),
    );
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "GHEE-500");
    expect(await screen.findByText("No price set — enter one")).toBeTruthy();
    expect(price(1).value).toBe("");
  });

  it("a price the user typed is never overwritten — not by a late suggestion, not by changing the customer", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CATALOG" }));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    fireEvent.change(price(1), { target: { value: "65" } });
    GET.mockResolvedValue(ok({ unitPrice: "99.0000", source: "CUSTOMER" }));
    const asked = GET.mock.calls.length;
    await pickCustomer("HOTEL-1");
    // The new customer's price was asked for and has arrived — and still did not overwrite the typed one.
    await waitFor(() => expect(GET.mock.calls.length).toBeGreaterThan(asked));
    await act(async () => {});
    expect(price(1).value).toBe("65");
  });

  it("a late answer for the previous customer never fills the price (audit M-4)", async () => {
    let answerForShop!: (value: unknown) => void;
    GET.mockImplementation((_path: string, init: { params: { query: { customerId: string } } }) =>
      init.params.query.customerId === "c-1"
        ? new Promise((resolve) => (answerForShop = resolve))
        : Promise.resolve(ok({ unitPrice: "99.0000", source: "CUSTOMER" })),
    );
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L"); // asks for SHOP-1's price — the answer is held back
    await pickCustomer("HOTEL-1"); // asks for HOTEL-1's — answered at once
    await waitFor(() => expect(price(1).value).toBe("99"));
    await act(async () => answerForShop(ok({ unitPrice: "68.0000", source: "CUSTOMER" })));
    expect(price(1).value).toBe("99"); // SHOP-1's late answer was ignored
  });

  it("when the new customer has no price, the old customer's price does not linger", async () => {
    GET.mockImplementation((_path: string, init: { params: { query: { customerId: string } } }) =>
      Promise.resolve(
        init.params.query.customerId === "c-1"
          ? ok({ unitPrice: "68.0000", source: "CUSTOMER" })
          : refused(400, { code: "SALES.PRICE_REQUIRED", message: "none", correlationId: "c" }),
      ),
    );
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    await pickCustomer("HOTEL-1");
    await waitFor(() => expect(price(1).value).toBe(""));
    expect(await screen.findByText("No price set — enter one")).toBeTruthy();
  });

  it("shows exact line and order totals", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "0.1000", source: "CATALOG" }));
    const { container } = renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("0.1"));
    fireEvent.change(within(line(1)).getByLabelText("Quantity"), { target: { value: "3" } });
    const amounts = [...container.querySelectorAll("data")].map((el) => el.getAttribute("value"));
    expect(amounts).toContain("0.3000"); // 3 × 0.1 — exact, not 0.30000000000000004
  });

  it("saves the draft with each product's unit, full scale and an Idempotency-Key, then opens it", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    POST.mockResolvedValue(ok({ id: "so-9" }, 201));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    fireEvent.change(within(line(1)).getByLabelText("Quantity"), { target: { value: "12" } });
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));

    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/sales-orders");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      customerId: "c-1",
      locationId: "wh-1",
      lines: [{ productId: "p-1", uomId: "u-l", quantity: "12.000000", unitPrice: "68.0000" }],
    });
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/sales/orders/so-9"));
  });

  it("an order says which day it is for: the day goes in the request as typed; left empty, none is sent", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    POST.mockResolvedValue(ok({ id: "so-9" }, 201));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    fireEvent.change(within(line(1)).getByLabelText("Quantity"), { target: { value: "2" } });
    fireEvent.change(screen.getByLabelText("Delivery day"), { target: { value: "2026-10-12" } });
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    expect(POST.mock.calls[0]![1].body.scheduledFor).toBe("2026-10-12");

    cleanup();
    POST.mockClear();
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    fireEvent.change(within(line(1)).getByLabelText("Quantity"), { target: { value: "2" } });
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    expect(POST.mock.calls[0]![1].body.scheduledFor).toBeUndefined();
  });

  it("a delivery day the server refuses is said at the day field, with the lines kept", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    POST.mockResolvedValue(
      refused(422, { code: "SALES.DELIVERY_DATE_INVALID", message: "x", correlationId: "c" }),
    );
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    fireEvent.change(within(line(1)).getByLabelText("Quantity"), { target: { value: "2" } });
    fireEvent.change(screen.getByLabelText("Delivery day"), { target: { value: "2020-01-01" } });
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    expect(await screen.findByText(/cannot be before the day the order is taken/i)).toBeTruthy();
    expect((within(line(1)).getByLabelText("Quantity") as HTMLInputElement).value).toBe("2");
  });

  it("will not save without a customer or a valid line", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    expect(await screen.findByText("Choose the customer.")).toBeTruthy();
    expect(screen.getByText("Choose a product.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("an archived customer from the backend lands on the customer field; the typed lines stay", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CATALOG" }));
    POST.mockResolvedValue(
      refused(409, { code: "SALES.CUSTOMER_INACTIVE", message: "x", correlationId: "c" }),
    );
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    fireEvent.change(within(line(1)).getByLabelText("Quantity"), { target: { value: "3" } });
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    expect(await screen.findByText(/customer is archived or no longer exists/i)).toBeTruthy();
    expect((within(line(1)).getByLabelText("Quantity") as HTMLInputElement).value).toBe("3");
  });

  it("an added line gets its suggestion too (appended rows must not count as 'typed')", async () => {
    GET.mockResolvedValueOnce(ok({ unitPrice: "68.0000", source: "CATALOG" }));
    GET.mockResolvedValueOnce(ok({ unitPrice: "950.0000", source: "CUSTOMER" }));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    await pickProduct(2, "GHEE-500");
    await waitFor(() => expect(price(2).value).toBe("950"));
    expect(screen.getByText("Customer price")).toBeTruthy();
  });

  it("an added line with no price at all says so", async () => {
    GET.mockResolvedValueOnce(ok({ unitPrice: "68.0000", source: "CATALOG" }));
    GET.mockResolvedValueOnce(
      refused(400, { code: "SALES.PRICE_REQUIRED", message: "none", correlationId: "c" }),
    );
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    await pickProduct(2, "GHEE-500");
    expect(await screen.findByText("No price set — enter one")).toBeTruthy();
  });

  it("a product with cases offers the unit; the price is asked per unit and the request carries the unit chosen", async () => {
    CONVERSIONS.mockReturnValue([
      { id: "c-1", productId: "p-1", fromUomId: "u-pcs", toUomId: "u-l", factor: "12" },
    ]);
    GET.mockImplementation((_p: string, init: { params: { query: { uomId: string } } }) =>
      Promise.resolve(
        ok({ unitPrice: init.params.query.uomId === "u-pcs" ? "840.0000" : "70.0000", source: "CUSTOMER" }),
      ),
    );
    POST.mockResolvedValue(ok({ id: "so-1" }, 201));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("70")); // per litre
    const unit = (await within(line(1)).findByRole("combobox", {
      name: "Unit of line 1",
    })) as HTMLSelectElement;
    fireEvent.change(unit, { target: { value: "u-pcs" } });
    await waitFor(() => expect(price(1).value).toBe("840")); // per pcs: asked again for the new unit
    fireEvent.change(within(line(1)).getByLabelText("Quantity"), { target: { value: "2" } });
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body.lines[0]).toMatchObject({
      uomId: "u-pcs",
      quantity: "2.000000",
      unitPrice: "840.0000",
    });
  });

  it("changing the product puts the line back in the new product's base unit, never a unit it does not have", async () => {
    CONVERSIONS.mockReturnValue([
      { id: "c-1", productId: "p-1", fromUomId: "u-box", toUomId: "u-l", factor: "6" },
    ]);
    GET.mockResolvedValue(ok({ unitPrice: "70.0000", source: "CUSTOMER" }));
    POST.mockResolvedValue(ok({ id: "so-1" }, 201));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    const unit = (await within(line(1)).findByRole("combobox", {
      name: "Unit of line 1",
    })) as HTMLSelectElement;
    fireEvent.change(unit, { target: { value: "u-box" } });
    await pickProduct(1, "GHEE-500"); // another product, base unit pcs
    fireEvent.change(within(line(1)).getByLabelText("Quantity"), { target: { value: "1" } });
    await waitFor(() => expect(price(1).value).toBe("70"));
    fireEvent.click(screen.getByRole("button", { name: "Save draft" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body.lines[0].uomId).toBe("u-pcs");
  });
});
