import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { fakeProductsGet } from "@test/fake-products";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CustomerPriceForm } from "./price-form.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { POST: (...a: unknown[]) => POST(...a), GET: (...a: unknown[]) => fakeProductsGet(a[0], a[1]) },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const units = [
  { id: "u-l", code: "L" },
  { id: "u-pcs", code: "pcs" },
];
const renderForm = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <CustomerPriceForm organizationId="org-1" customerId="c-1" timeZone="Asia/Dhaka" units={units} />
    </QueryClientProvider>,
  );
/** Type a product code and move on: the form must hold the product that text names (found by the server). */
const chooseProduct = async (code: string) => {
  const box = screen.getByRole("combobox", { name: /^Product/ }) as HTMLInputElement;
  fireEvent.change(box, { target: { value: code } });
  fireEvent.blur(box);
  await waitFor(() => expect(box.value).toMatch(/ — /));
};
const fill = async (product: string, price: string, starts = "2026-10-10T13:36") => {
  await chooseProduct(product);
  fireEvent.change(screen.getByLabelText(/^Price/), { target: { value: price } });
  fireEvent.change(screen.getByLabelText(/^Starts/), { target: { value: starts } });
};

describe("CustomerPriceForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("starts at the organization's clock, with nothing chosen", () => {
    renderForm();
    expect((screen.getByLabelText(/^Starts/) as HTMLInputElement).value).toMatch(
      /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/,
    );
    expect((screen.getByLabelText(/^Price/) as HTMLInputElement).value).toBe("");
  });

  it("shows the unit of the chosen product beside the price", async () => {
    renderForm();
    await chooseProduct("GHEE-500");
    expect(screen.getByText("Per pcs")).toBeTruthy();
  });

  it("saves with the product's unit, full-scale price, the zone's instant and an Idempotency-Key, then clears the form", async () => {
    POST.mockResolvedValue(ok({ id: "cp-1" }));
    renderForm();
    await fill("MILK-1L", "68.5");
    fireEvent.click(screen.getByRole("button", { name: "Save price" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/customer-prices");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toEqual({
      organizationId: "org-1",
      customerId: "c-1",
      productId: "p-1",
      uomId: "u-l",
      unitPrice: "68.5000",
      effectiveFrom: "2026-10-10T07:36:00.000Z",
    });
    await waitFor(() => expect(success).toHaveBeenCalledWith("Price saved"));
    expect((screen.getByLabelText(/^Price/) as HTMLInputElement).value).toBe("");
    expect(refresh).toHaveBeenCalled();
  });

  it("a price that already exists for that moment is refused on the 'Starts' field and the input is kept", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "SALES.CUSTOMER_PRICE_EXISTS", message: "exists", correlationId: "c" }),
    );
    renderForm();
    await fill("MILK-1L", "68.5");
    fireEvent.click(screen.getByRole("button", { name: "Save price" }));
    expect(await screen.findByText(/Prices are never edited/)).toBeTruthy();
    expect((screen.getByLabelText(/^Price/) as HTMLInputElement).value).toBe("68.5");
  });

  it("will not save without a product or with a price of 0", async () => {
    renderForm();
    fireEvent.change(screen.getByLabelText(/^Price/), { target: { value: "0" } });
    fireEvent.click(screen.getByRole("button", { name: "Save price" }));
    expect(await screen.findByText("Choose a product.")).toBeTruthy();
    expect(screen.getByText(/above 0/)).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });
});
