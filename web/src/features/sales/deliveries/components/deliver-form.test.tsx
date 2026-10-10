import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { DeliverableLine } from "../mappers";
import { DeliverForm } from "./deliver-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a) }, unwrap: dataOrThrow };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const lines: DeliverableLine[] = [
  {
    id: "l-1",
    productCode: "MILK",
    productName: "Milk 1 L",
    uomCode: "L",
    ordered: "10.000000",
    delivered: "4.000000",
    remaining: "6.000000",
    unitPrice: "70.0000",
  },
  {
    id: "l-2",
    productCode: "GHEE",
    productName: "Ghee 500 g",
    uomCode: "pcs",
    ordered: "3.000000",
    delivered: "0.000000",
    remaining: "3.000000",
    unitPrice: "950.0000",
  },
];
const renderForm = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <DeliverForm
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        currency="BDT"
        order={{ id: "so-1", orderNo: "SO-000007", customerName: "Banani Mini Mart", warehouseCode: "WH-A" }}
        lines={lines}
      />
    </QueryClientProvider>,
  );
const row = (name: string) => screen.getByRole("group", { name });
const qty = (name: string) => within(row(name)).getByLabelText("Delivering now") as HTMLInputElement;

describe("DeliverForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("is pre-filled with everything open and shows the exact value leaving", () => {
    const { container } = renderForm();
    expect(qty("Milk 1 L").value).toBe("6");
    expect(qty("Ghee 500 g").value).toBe("3");
    const amounts = [...container.querySelectorAll("data")].map((el) => el.getAttribute("value"));
    expect(amounts.at(-1)).toBe("3270.0000"); // 6 × 70 + 3 × 950
  });

  it("a complete delivery is one click: sends every open line at full scale with an Idempotency-Key", async () => {
    POST.mockResolvedValue(ok({ id: "dlv-1" }));
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Deliver goods" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/deliveries");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body.salesOrderId).toBe("so-1");
    expect(init.body.lines).toEqual([
      { salesOrderLineId: "l-1", quantity: "6.000000" },
      { salesOrderLineId: "l-2", quantity: "3.000000" },
    ]);
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/sales/deliveries/dlv-1"));
  });

  it("a short delivery: lower one line, clear another — only what left is sent", async () => {
    POST.mockResolvedValue(ok({ id: "dlv-2" }));
    renderForm();
    fireEvent.change(qty("Milk 1 L"), { target: { value: "2.5" } });
    fireEvent.change(qty("Ghee 500 g"), { target: { value: "" } });
    fireEvent.click(screen.getByRole("button", { name: "Deliver goods" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![1].body.lines).toEqual([{ salesOrderLineId: "l-1", quantity: "2.500000" }]);
  });

  it("blocks delivering more than is open, on that line, and sends nothing", async () => {
    renderForm();
    fireEvent.change(qty("Milk 1 L"), { target: { value: "6.5" } });
    fireEvent.click(screen.getByRole("button", { name: "Deliver goods" }));
    expect(await screen.findByText("Only 6 still to deliver.")).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
  });

  it("Clear quantities then Deliver everything open restores the quick fill; delivering nothing is refused", async () => {
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Clear quantities" }));
    fireEvent.click(screen.getByRole("button", { name: "Deliver goods" }));
    expect(await screen.findByText("Enter a quantity for at least one line.")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Deliver everything open" }));
    expect(qty("Ghee 500 g").value).toBe("3");
  });

  it("a refusal the backend still gives is shown, and the typed quantities stay", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "SALES.OVER_DELIVERY", message: "over", correlationId: "c-1" }),
    );
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Deliver goods" }));
    expect(await screen.findByText(/more than was ordered/i)).toBeTruthy();
    expect(push).not.toHaveBeenCalled();
    expect(qty("Milk 1 L").value).toBe("6");
  });
});
