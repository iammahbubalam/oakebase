import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { fakeCustomersGet } from "@test/fake-customers";
import { fakeProductsGet } from "@test/fake-products";
import { afterEach, describe, expect, it, vi } from "vitest";
import { QuickSaleForm } from "./quick-sale-form.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
const GET = vi.fn();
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
          ? Promise.resolve({ data: [], response: new Response(null, { status: 200 }) })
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
  places: [{ id: "w-1", label: "Main store (WH-A)" }],
  units: [
    { id: "u-l", code: "L" },
    { id: "u-pcs", code: "pcs" },
  ],
  paymentPlaceIds: ["w-1"],
};
const renderForm = (over: Partial<typeof props> = {}) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <QuickSaleForm {...props} {...over} />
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
const qty = (n: number, v: string) =>
  fireEvent.change(within(line(n)).getByLabelText("Quantity"), { target: { value: v } });

const saleResponse = (withReceipt: boolean) => ({
  order: { id: "so-1", orderNo: "SO-000001", customerName: "Banani Mini Mart" },
  delivery: { id: "dl-1", deliveryNo: "DLV-000001" },
  invoice: { id: "inv-1", invoiceNo: "INV-000001", lines: [{ quantity: "2.000000", unitPrice: "68.0000" }] },
  receipt: withReceipt ? { id: "rc-1", receiptNo: "RCP-000001", amount: "136.0000" } : null,
});

describe("QuickSaleForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("starts paid in full by cash; without SALES.RECEIVE it can only be on account", () => {
    renderForm();
    expect((screen.getByLabelText("Paid in full now") as HTMLInputElement).checked).toBe(true);
    cleanup();
    renderForm({ paymentPlaceIds: [] });
    expect(screen.queryByLabelText("Paid in full now")).toBeNull();
    expect((screen.getByLabelText("Not paid yet (on account)") as HTMLInputElement).checked).toBe(true);
    expect(screen.getByText(/payment cannot be taken here/i)).toBeTruthy();
  });

  it("taking payment follows the chosen place: offered where it may be taken, off (on account) where it may not", () => {
    renderForm({
      places: [
        { id: "w-1", label: "Main store (WH-A)" },
        { id: "w-2", label: "Depot (WH-B)" },
      ],
      paymentPlaceIds: ["w-1"],
    });
    const place = screen.getByLabelText(/^Sold from/);
    fireEvent.change(place, { target: { value: "w-1" } });
    expect(screen.getByLabelText("Paid in full now")).toBeTruthy();
    fireEvent.change(place, { target: { value: "w-2" } });
    expect(screen.queryByLabelText("Paid in full now")).toBeNull();
    expect((screen.getByLabelText("Not paid yet (on account)") as HTMLInputElement).checked).toBe(true);
  });

  it("an existing customer's price is filled from their own price", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    expect(screen.getByText("Customer price")).toBeTruthy();
  });

  it("a new customer's price is the list price", async () => {
    GET.mockResolvedValue(
      ok({ id: "pr", productId: "p-1", organizationId: "org-1", price: "75.0000", version: 1 }),
    );
    renderForm();
    fireEvent.click(screen.getByLabelText("New customer"));
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("75"));
    expect(GET.mock.calls[0]![0]).toBe("/api/v1/products/{productId}/price");
    expect(screen.getByText("List price")).toBeTruthy();
  });

  it("switching the buyer re-asks for prices, and a late answer for the previous buyer is ignored", async () => {
    let answerForShop!: (value: unknown) => void;
    GET.mockImplementation((_path: string, init: { params: { query: { customerId?: string } } }) =>
      init.params.query.customerId === "c-1"
        ? new Promise((resolve) => (answerForShop = resolve))
        : Promise.resolve(ok({ unitPrice: "99.0000", source: "CUSTOMER" })),
    );
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L"); // asks for SHOP-1's price, held back
    await pickCustomer("HOTEL-1");
    await waitFor(() => expect(price(1).value).toBe("99"));
    await act(async () => answerForShop(ok({ unitPrice: "68.0000", source: "CUSTOMER" })));
    expect(price(1).value).toBe("99");
  });

  it("records an existing customer's sale paid in full: exact total, one Idempotency-Key, then the links to all four documents", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    POST.mockResolvedValue(ok(saleResponse(true), 201));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    qty(1, "2");
    fireEvent.click(screen.getByRole("button", { name: "Record sale" }));

    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/sales-orders/quick-sale");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      customerId: "c-1",
      newCustomer: undefined,
      amountPaidNow: "136.0000",
      paymentMethod: "CASH",
      lines: [{ productId: "p-1", uomId: "u-l", quantity: "2.000000", unitPrice: "68.0000" }],
    });
    expect(await screen.findByRole("heading", { name: "Sale recorded" })).toBeTruthy();
    for (const [name, href] of [
      ["SO-000001", "/demo/sales/orders/so-1"],
      ["DLV-000001", "/demo/sales/deliveries/dl-1"],
      ["INV-000001", "/demo/sales/invoices/inv-1"],
      ["RCP-000001", "/demo/sales/receipts/rc-1"],
    ] as const) {
      expect(screen.getByRole("link", { name }).getAttribute("href")).toBe(href);
    }
  });

  it("a sale on account has no receipt link, and 'New sale' gives back an empty form", async () => {
    POST.mockResolvedValue(ok(saleResponse(false), 201));
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    qty(1, "2");
    fireEvent.click(screen.getByLabelText("Not paid yet (on account)"));
    fireEvent.click(screen.getByRole("button", { name: "Record sale" }));
    await screen.findByRole("heading", { name: "Sale recorded" });
    expect(POST.mock.calls[0]![1].body.amountPaidNow).toBeUndefined();
    expect(screen.queryByRole("link", { name: /^RCP-/ })).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "New sale" }));
    expect((customerBox() as HTMLInputElement).value).toBe("");
  });

  it("a new customer is sent as newCustomer with their category", async () => {
    POST.mockResolvedValue(ok(saleResponse(true), 201));
    GET.mockResolvedValue(
      ok({ price: "50.0000", version: 1, id: "x", productId: "p-2", organizationId: "org-1" }),
    );
    renderForm();
    fireEvent.click(screen.getByLabelText("New customer"));
    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: "Walk-in" } });
    fireEvent.change(screen.getByLabelText(/^Phone/), { target: { value: "01711000999" } });
    fireEvent.change(screen.getByLabelText("Price category"), { target: { value: "KHUCHRA" } });
    await pickProduct(1, "GHEE-500");
    await waitFor(() => expect(price(1).value).toBe("50"));
    qty(1, "1");
    fireEvent.click(screen.getByRole("button", { name: "Record sale" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body).toMatchObject({
      customerId: undefined,
      newCustomer: { name: "Walk-in", phone: "01711000999", priceCategory: "KHUCHRA" },
    });
  });

  it("will not record without a customer or a priced line, and says where", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Record sale" }));
    expect(await screen.findByText("Choose the customer.")).toBeTruthy();
    expect(screen.getByText("Choose a product.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("shows the backend's refusal on the right field and keeps what was typed (not enough stock)", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    POST.mockResolvedValue(
      refused(409, { code: "INVENTORY.INSUFFICIENT_STOCK", message: "x", correlationId: "c" }),
    );
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    qty(1, "500");
    fireEvent.click(screen.getByRole("button", { name: "Record sale" }));
    expect(await screen.findByText(/not enough stock/i)).toBeTruthy();
    expect((within(line(1)).getByLabelText("Quantity") as HTMLInputElement).value).toBe("500");
    expect(screen.queryByRole("heading", { name: "Sale recorded" })).toBeNull();
  });

  it("pressing Record sale twice records one sale", async () => {
    GET.mockResolvedValue(ok({ unitPrice: "68.0000", source: "CUSTOMER" }));
    let finish!: (value: unknown) => void;
    POST.mockReturnValue(new Promise((resolve) => (finish = resolve)));
    renderForm();
    await pickCustomer("SHOP-1");
    await pickProduct(1, "MILK-1L");
    await waitFor(() => expect(price(1).value).toBe("68"));
    qty(1, "1");
    const button = screen.getByRole("button", { name: "Record sale" });
    fireEvent.click(button);
    fireEvent.click(button);
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    await act(async () => finish(ok(saleResponse(true), 201)));
  });
});
