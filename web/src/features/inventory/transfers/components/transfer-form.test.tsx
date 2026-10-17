import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { fakeProductsGet } from "@test/fake-products";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { StockLocation } from "../../locations/mappers";
import { TransferForm } from "./transfer-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn(), message: vi.fn() },
}));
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

const place = (id: string, name: string): StockLocation => ({
  id,
  code: id.toUpperCase(),
  name,
  label: `${name} (${id.toUpperCase()})`,
  typeCode: null,
});
const dc = place("dc", "Dhaka centre");
const shop = place("shop", "Gulshan shop");
const other = place("ctg", "Chattogram shop");
const base = {
  organizationId: "org-1",
  orgSlug: "demo",
  timeZone: "Asia/Dhaka",
  places: [dc, shop, other],
};

type Props = Partial<React.ComponentProps<typeof TransferForm>>;
const renderForm = (over: Props = {}) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <TransferForm {...base} requestInto={[]} sendFrom={[]} receiveAt={[]} {...over} />
    </QueryClientProvider>,
  );
const radio = (name: RegExp) => screen.getByRole("radio", { name }) as HTMLInputElement;
/** Type a product code and move on: the line must hold the product that text names (found by the server). */
const fillLine = async () => {
  const box = screen.getByRole("combobox", { name: /^Product/ }) as HTMLInputElement;
  fireEvent.change(box, { target: { value: "MILK-1L" } });
  fireEvent.blur(box);
  await waitFor(() => expect(box.value).toMatch(/ — /));
  fireEvent.change(screen.getByLabelText(/^Quantity/), { target: { value: "8" } });
};

describe("TransferForm — which ways in are offered", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("a shop that may only ask can ask, and cannot send or move", () => {
    renderForm({ requestInto: [shop] });
    expect(radio(/^Ask for stock/).disabled).toBe(false);
    expect(radio(/^Send stock out/).disabled).toBe(true);
    expect(radio(/^Move it now/).disabled).toBe(true);
    expect(radio(/^Ask for stock/).checked).toBe(true);
  });

  it("a centre that may only send starts on Send", () => {
    renderForm({ sendFrom: [dc] });
    expect(radio(/^Send stock out/).checked).toBe(true);
    expect(radio(/^Ask for stock/).disabled).toBe(true);
    expect(radio(/^Move it now/).disabled).toBe(true); // moving needs the right to receive too
  });

  it("someone who may both send and receive can move; the places offered are their own, never the same one twice", () => {
    renderForm({ sendFrom: [dc, shop], receiveAt: [shop, other] });
    fireEvent.click(radio(/^Move it now/));
    const from = screen.getByLabelText(/^Move it from/) as HTMLSelectElement;
    const to = screen.getByLabelText(/^Move it to/) as HTMLSelectElement;
    expect(Array.from(from.options).map((o) => o.value)).toEqual(["", "dc", "shop"]);
    expect(Array.from(to.options).map((o) => o.value)).toEqual(["", "shop", "ctg"]);
    fireEvent.change(from, { target: { value: "shop" } });
    expect(
      Array.from((screen.getByLabelText(/^Move it to/) as HTMLSelectElement).options).map((o) => o.value),
    ).toEqual(["", "ctg"]);
  });
});

describe("TransferForm — what each way in sends", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("asking: a request document, the asking place at the receiving end", async () => {
    POST.mockResolvedValue(ok({ id: "t-1", transferNo: "TRF-1", status: "REQUESTED" }));
    renderForm({ requestInto: [shop] });
    fireEvent.change(screen.getByLabelText(/^Ask for it from/), { target: { value: "dc" } });
    await fillLine();
    fireEvent.click(screen.getByRole("button", { name: "Request stock" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/stock-transfers");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({ mode: "REQUEST", fromLocationId: "dc", toLocationId: "shop" });
    await waitFor(() => expect(success).toHaveBeenCalledWith("TRF-1 requested"));
    expect(push).toHaveBeenCalledWith("/demo/inventory/transfers/t-1");
  });

  it("moving now: one instant call, not a transfer document, and it lands on the finished transfer", async () => {
    POST.mockResolvedValue(ok({ transferId: "t-9", transferNo: "TRF-9", in: {}, out: {} }));
    renderForm({ sendFrom: [dc], receiveAt: [shop] });
    fireEvent.click(radio(/^Move it now/));
    fireEvent.change(screen.getByLabelText(/^Move it from/), { target: { value: "dc" } });
    fireEvent.change(screen.getByLabelText(/^Move it to/), { target: { value: "shop" } });
    await fillLine();
    fireEvent.click(screen.getByRole("button", { name: "Move stock" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/inventory/transfers");
    expect(init.body).toMatchObject({
      productId: "p-1",
      quantity: "8.000000",
      fromLocationId: "dc",
      toLocationId: "shop",
    });
    expect(init.body.mode).toBeUndefined();
    await waitFor(() => expect(success).toHaveBeenCalledWith("TRF-9 moved"));
    expect(push).toHaveBeenCalledWith("/demo/inventory/transfers/t-9");
  });

  it("a move takes one product: a second one is refused before anything is sent", async () => {
    renderForm({ sendFrom: [dc], receiveAt: [shop] });
    fireEvent.click(radio(/^Move it now/));
    fireEvent.change(screen.getByLabelText(/^Move it from/), { target: { value: "dc" } });
    fireEvent.change(screen.getByLabelText(/^Move it to/), { target: { value: "shop" } });
    await fillLine();
    expect((screen.getByText("Add product").closest("button") as HTMLButtonElement).hidden).toBe(true); // hidden while moving
    fireEvent.click(radio(/^Send stock out/));
    fireEvent.click(screen.getByRole("button", { name: "Add product" }));
    fireEvent.click(radio(/^Move it now/));
    fireEvent.click(screen.getByRole("button", { name: "Move stock" }));
    expect(await screen.findByText(/Moving stock now takes one product/)).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("not enough stock at the sending place is shown on the product lines, in plain words, and the values stay", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "INVENTORY.INSUFFICIENT_STOCK", message: "x", correlationId: "c" }),
    );
    renderForm({ sendFrom: [dc] });
    fireEvent.change(screen.getByLabelText(/^Send it to/), { target: { value: "shop" } });
    await fillLine();
    fireEvent.click(screen.getByRole("button", { name: "Send stock" }));
    expect(
      await screen.findByText("The place that sends does not hold enough of a product for this."),
    ).toBeTruthy();
    expect((screen.getByLabelText(/^Quantity/) as HTMLInputElement).value).toBe("8");
  });

  it("a destination that cannot hold stock (a stale page) is refused on the destination field", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "INVENTORY.LOCATION_CANNOT_HOLD_STOCK", message: "x", correlationId: "c" }),
    );
    renderForm({ sendFrom: [dc] });
    fireEvent.change(screen.getByLabelText(/^Send it to/), { target: { value: "shop" } });
    await fillLine();
    fireEvent.click(screen.getByRole("button", { name: "Send stock" }));
    expect(await screen.findByText(/not set up to hold stock/)).toBeTruthy();
  });
});
