import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ReservationsList } from "./reservations-list.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }) }));
const GET = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      // A row names its product through one read of that product (`ProductName`).
      GET: (...a: unknown[]) =>
        String(a[0]).startsWith("/api/v1/products/")
          ? Promise.resolve({
              data: { id: "p-1", code: "MILK", name: "Fresh milk" },
              response: new Response(null, { status: 200 }),
            })
          : GET(...a),
      POST: vi.fn(),
    },
    unwrap: dataOrThrow,
  };
});
const page = (items: object[]) => ({
  data: { items, nextCursor: null },
  response: new Response(null, { status: 200 }),
});
const reservation = (over: object) => ({
  id: "r-1",
  locationId: "w-1",
  productId: "p-1",
  batchId: null,
  quantity: "10.000000",
  quantityConsumed: "4.000000",
  remaining: "6.000000",
  sourceDocType: "SALES_ORDER",
  sourceDocId: "so-1",
  sourceDocLineId: "l-1",
  status: "ACTIVE",
  expiresAt: "2026-11-01T00:00:00Z",
  version: 1,
  ...over,
});

const renderList = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <ReservationsList
        organizationId="org-1"
        orgSlug="acme"
        locationId="w-1"
        filters={{ locationId: "w-1" }}
        timeZone="Asia/Dhaka"
      />
    </QueryClientProvider>,
  );

describe("ReservationsList", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("shows reserved, delivered and still held, the product's name, and a link to the order", async () => {
    GET.mockResolvedValue(page([reservation({})]));
    renderList();
    expect(await screen.findByText("MILK — Fresh milk")).toBeTruthy();
    expect(screen.getByRole("link", { name: "Sales order" }).getAttribute("href")).toBe(
      "/acme/sales/orders/so-1",
    );
    expect(screen.getByText("Active")).toBeTruthy();
    const cells = screen.getAllByRole("cell").map((c) => c.textContent);
    expect(cells).toContain("10");
    expect(cells).toContain("4");
    expect(cells).toContain("6");
  });

  it("a finished reservation holds nothing, so 'still held' is a dash", async () => {
    GET.mockResolvedValue(
      page([reservation({ status: "CONSUMED", quantityConsumed: "10.000000", remaining: "0.000000" })]),
    );
    renderList();
    expect(await screen.findByText("MILK — Fresh milk")).toBeTruthy();
    expect(screen.getAllByRole("cell").map((c) => c.textContent)).toContain("—");
  });

  it("asks the backend for this place only", async () => {
    GET.mockResolvedValue(page([]));
    renderList();
    await waitFor(() => expect(GET).toHaveBeenCalled());
    expect(GET.mock.calls[0]![1].params.query).toMatchObject({ locationId: "w-1" });
    expect(await screen.findByText("No reservations")).toBeTruthy();
  });

  it("a failed load says so instead of 'No reservations'", async () => {
    GET.mockResolvedValue({
      error: { code: "COMMON.INTERNAL", message: "boom" },
      response: new Response(null, { status: 500 }),
    });
    renderList();
    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(screen.queryByText("No reservations")).toBeNull();
  });
});
