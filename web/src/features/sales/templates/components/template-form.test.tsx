import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { fakeProductsGet } from "@test/fake-products";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Template } from "../mappers";
import { TemplateForm } from "./template-form.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      POST: (...a: unknown[]) => POST(...a),
      PUT: (...a: unknown[]) => PUT(...a),
      GET: (...a: unknown[]) => fakeProductsGet(a[0], a[1]),
    },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object, status = 200) => ({ data: body, response: new Response(null, { status }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const props = {
  organizationId: "org-1",
  customerId: "c-1",
  today: "2026-10-12",
  places: [{ id: "w-1", label: "Main store (WH-A)" }],
  units: [{ id: "u-l", code: "L" }],
};
const renderForm = (extra: Partial<React.ComponentProps<typeof TemplateForm>> = {}) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <TemplateForm {...props} {...extra} />
    </QueryClientProvider>,
  );
const slot = (n: number) => screen.getByRole("group", { name: `Delivery ${n}` });
const fillSlot = async (n: number, product: string, quantity: string) => {
  const box = within(slot(n)).getByRole("combobox", { name: "Product" }) as HTMLInputElement;
  fireEvent.change(box, { target: { value: product } });
  fireEvent.blur(box);
  await waitFor(() => expect(box.value).toMatch(/ — /)); // the slot holds the product the code names
  fireEvent.change(within(slot(n)).getByLabelText("Quantity"), { target: { value: quantity } });
};

const existing = {
  id: "t-1",
  version: 4,
  status: "ACTIVE",
  locationId: "w-1",
  everyNWeeks: 1,
  startsOn: "2026-10-12",
  endsOn: null,
  memo: null,
  slots: [
    { kind: "WEEKDAY", weekday: 1, monthDay: null, onDate: null, productId: "p-1", quantity: "5.000000" },
  ],
} as unknown as Template;

describe("TemplateForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("starts with the only place chosen, today as the first day, and one weekday delivery", () => {
    renderForm();
    expect((screen.getByLabelText(/^Delivers from/) as HTMLSelectElement).value).toBe("w-1");
    expect((screen.getByLabelText(/^First day/) as HTMLInputElement).value).toBe("2026-10-12");
    expect((within(slot(1)).getByLabelText("When") as HTMLSelectElement).value).toBe("WEEKDAY");
  });

  it("each kind shows the field it needs; every-N-weeks only when a weekday delivery exists", () => {
    renderForm();
    expect(screen.getByLabelText(/Every … weeks/)).toBeTruthy();
    fireEvent.change(within(slot(1)).getByLabelText("When"), { target: { value: "MONTH_DAY" } });
    expect(within(slot(1)).getByLabelText("Day of month")).toBeTruthy();
    expect(screen.queryByLabelText(/Every … weeks/)).toBeNull();
    fireEvent.change(within(slot(1)).getByLabelText("When"), { target: { value: "DATE" } });
    expect(within(slot(1)).getByLabelText("Date")).toBeTruthy();
    fireEvent.change(within(slot(1)).getByLabelText("When"), { target: { value: "DAILY" } });
    expect(within(slot(1)).queryByLabelText("Weekday")).toBeNull();
  });

  it("creates with an Idempotency-Key, the product's unit and full-scale quantity", async () => {
    POST.mockResolvedValue(ok({ id: "t-9" }, 201));
    renderForm();
    fireEvent.change(within(slot(1)).getByLabelText("Weekday"), { target: { value: "5" } });
    await fillSlot(1, "MILK-1L", "5");
    fireEvent.click(screen.getByRole("button", { name: "Create standing order" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/recurring-order-templates");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      organizationId: "org-1",
      customerId: "c-1",
      locationId: "w-1",
      everyNWeeks: 1,
      startsOn: "2026-10-12",
      slots: [{ kind: "WEEKDAY", weekday: 5, productId: "p-1", uomId: "u-l", quantity: "5.000000" }],
    });
    await waitFor(() => expect(success).toHaveBeenCalledWith("Standing order created"));
  });

  it("a second standing order for the customer is refused with the reason, and the input is kept", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "SALES.RECURRING_ORDER_TEMPLATE_EXISTS", message: "x", correlationId: "c" }),
    );
    renderForm();
    await fillSlot(1, "MILK-1L", "5");
    fireEvent.click(screen.getByRole("button", { name: "Create standing order" }));
    expect(await screen.findByText(/already has a standing order/)).toBeTruthy();
    expect((within(slot(1)).getByLabelText("Quantity") as HTMLInputElement).value).toBe("5");
  });

  it("changing an existing one sends the version shown as If-Match and no place", async () => {
    PUT.mockResolvedValue(ok({ ...existing, version: 5 }));
    renderForm({ template: existing });
    expect(screen.queryByLabelText(/^Delivers from/)).toBeNull();
    fireEvent.change(within(slot(1)).getByLabelText("Quantity"), { target: { value: "7.5" } });
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/recurring-order-templates/{id}");
    expect(init.params.path.id).toBe("t-1");
    expect(init.params.header["If-Match"]).toBe('"4"');
    expect(Object.keys(init.body).sort()).toEqual(["endsOn", "everyNWeeks", "memo", "slots", "startsOn"]);
    expect(init.body.slots[0].quantity).toBe("7.500000");
  });

  it("someone else saved first: the stale warning shows and nothing is lost", async () => {
    PUT.mockResolvedValue(
      refused(412, { code: "COMMON.VERSION_CONFLICT", message: "x", correlationId: "c" }),
    );
    renderForm({ template: existing });
    fireEvent.change(within(slot(1)).getByLabelText("Quantity"), { target: { value: "7" } });
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
    expect(await screen.findByText(/Someone saved this standing order after you opened it/)).toBeTruthy();
    expect((within(slot(1)).getByLabelText("Quantity") as HTMLInputElement).value).toBe("7");
  });

  it("will not save without a product or quantity, and says where", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Create standing order" }));
    expect(await screen.findByText("Choose a product.")).toBeTruthy();
    expect(screen.getByText(/Enter a quantity above 0/)).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("deliveries can be added and removed, but the last one cannot", () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Add delivery" }));
    expect(screen.getAllByRole("group", { name: /^Delivery / })).toHaveLength(2);
    fireEvent.click(screen.getByRole("button", { name: "Remove delivery 2" }));
    expect((screen.getByRole("button", { name: "Remove delivery 1" }) as HTMLButtonElement).disabled).toBe(
      true,
    );
  });
});
