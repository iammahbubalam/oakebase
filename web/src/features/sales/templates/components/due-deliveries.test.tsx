import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { DueDelivery } from "../mappers";
import { DueDeliveries } from "./due-deliveries.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn(), message: vi.fn() },
}));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a), GET: vi.fn() }, unwrap: dataOrThrow };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });

const due = (over: Partial<DueDelivery>): DueDelivery =>
  ({
    templateId: "t-1",
    customerId: "c-1",
    customerCode: "SHOP-1",
    customerName: "Banani Mini Mart",
    locationCode: "WH-A",
    date: "2026-10-12",
    lines: [{ productId: "p-1", productName: "Milk", uomCode: "L", quantity: "5.000000" }],
    orderId: null,
    orderNo: null,
    orderStatus: null,
    deliveryPoint: null,
    ...over,
  }) as DueDelivery;

const renderDue = (deliveries: DueDelivery[], canPrepare = true) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <DueDeliveries
        organizationId="org-1"
        orgSlug="demo"
        date="2026-10-12"
        deliveries={deliveries}
        canPrepare={canPrepare}
      />
    </QueryClientProvider>,
  );

describe("DueDeliveries", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("a customer whose place is known gets Open in Maps; one without gets nothing (the server sends no place to people who may not read customers)", () => {
    renderDue([
      due({
        templateId: "t-1",
        customerName: "Banani Mini Mart",
        deliveryPoint: { latitude: "23.780600", longitude: "90.415000" },
      }),
      due({ templateId: "t-2", customerName: "Seagull Hotel", customerCode: "HOTEL-1" }),
    ]);
    const links = screen.getAllByRole("link", { name: "Open in Maps" });
    expect(links).toHaveLength(1);
    expect(links[0]!.getAttribute("href")).toContain("query=23.780600%2C90.415000");
  });

  it("says nothing is due when nothing is", () => {
    renderDue([]);
    expect(screen.getByText("Nothing is due on this date")).toBeTruthy();
  });

  it("rows without an order are ticked; a row with an order links to it and cannot be ticked", () => {
    renderDue([
      due({}),
      due({
        templateId: "t-2",
        customerName: "Seagull Hotel",
        orderId: "so-1",
        orderNo: "SO-000001",
        orderStatus: "DRAFT",
      }),
    ]);
    expect((screen.getByLabelText("Prepare an order for Banani Mini Mart") as HTMLInputElement).checked).toBe(
      true,
    );
    expect(screen.queryByLabelText("Prepare an order for Seagull Hotel")).toBeNull();
    expect(screen.getByRole("link", { name: /SO-000001/ }).getAttribute("href")).toBe(
      "/demo/sales/orders/so-1",
    );
  });

  it("prepares the ticked rows for the date with an Idempotency-Key", async () => {
    POST.mockResolvedValue(ok({ orders: [{ id: "so-9" }] }));
    renderDue([due({}), due({ templateId: "t-3", customerName: "Dhaka Dairy" })]);
    fireEvent.click(screen.getByLabelText("Prepare an order for Dhaka Dairy")); // untick
    fireEvent.click(screen.getByRole("button", { name: "Prepare 1 draft order" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/recurring-order-templates/due/drafts");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toEqual({ date: "2026-10-12", templateIds: ["t-1"] });
    await waitFor(() => expect(success).toHaveBeenCalledWith("1 draft order prepared"));
  });

  it("with nothing ticked the button is off", () => {
    renderDue([due({})]);
    fireEvent.click(screen.getByLabelText("Prepare an order for Banani Mini Mart"));
    expect(
      (screen.getByRole("button", { name: /Prepare 0 draft orders/ }) as HTMLButtonElement).disabled,
    ).toBe(true);
  });

  it("without permission to sell there are no ticks and no button", () => {
    renderDue([due({})], false);
    expect(screen.queryByRole("checkbox")).toBeNull();
    expect(screen.queryByRole("button", { name: /Prepare/ })).toBeNull();
  });

  it("a refusal is shown and nothing is claimed as prepared", async () => {
    POST.mockResolvedValue({
      error: { code: "COMMON.FORBIDDEN", message: "no", correlationId: "c" },
      response: new Response(null, { status: 403 }),
    });
    renderDue([due({})]);
    fireEvent.click(screen.getByRole("button", { name: "Prepare 1 draft order" }));
    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(success).not.toHaveBeenCalled();
  });
});
