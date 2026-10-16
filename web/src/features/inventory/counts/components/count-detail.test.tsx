import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { StockCount } from "../mappers";
import { CountDetail } from "./count-detail";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn(), push: vi.fn() }) }));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn(), message: vi.fn() } }));
vi.mock("@/data/api/browser", () => ({
  api: { GET: vi.fn(), POST: vi.fn(), PUT: vi.fn() },
  unwrap: vi.fn(),
}));

const base = (over: Partial<StockCount> = {}): StockCount => ({
  id: "c-1",
  organizationId: "org-1",
  countNo: "CNT-1",
  location: { id: "shop", code: "GUL", name: "Gulshan shop" },
  orgUnitId: null,
  status: "POSTED",
  occurredAt: "2026-10-16T08:00:00Z",
  memo: "Month end",
  postedAt: "2026-10-16T10:00:00Z",
  postedBy: "u",
  bookQuantityVisible: true,
  version: 5,
  lineCount: 3,
  lines: [
    {
      id: "1",
      lineNo: 1,
      productId: "p-1",
      productCode: "MILK",
      productName: "Milk 1 L",
      batchId: null,
      countedQuantity: "7.000000",
      unitCost: null,
      reason: "DAMAGE",
      expectedQuantity: "10.000000",
      variance: "-3.000000",
      varianceValue: "-120.0000",
    },
    {
      id: "2",
      lineNo: 2,
      productId: "p-2",
      productCode: "GHEE",
      productName: "Ghee 500 g",
      batchId: null,
      countedQuantity: "6.000000",
      unitCost: "40.0000",
      reason: null,
      expectedQuantity: "4.000000",
      variance: "2.000000",
      varianceValue: "80.0000",
    },
    {
      id: "3",
      lineNo: 3,
      productId: "p-3",
      productCode: "SALT",
      productName: "Salt",
      batchId: null,
      countedQuantity: null,
      unitCost: null,
      reason: null,
      expectedQuantity: "5.000000",
      variance: null,
      varianceValue: null,
    },
  ] as never,
  ...over,
});
const none = { edit: false, cancel: false, post: false };
const renderDetail = (count: StockCount) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <CountDetail
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        currency="BDT"
        count={count}
        actions={none}
        products={[]}
        batchLabels={new Map()}
      />
    </QueryClientProvider>,
  );

describe("CountDetail — a finished count", () => {
  afterEach(cleanup);

  it("shows what was counted against what the books said, the difference and its worth, with the reason for a shortage", () => {
    renderDetail(base());
    const milk = within(screen.getByRole("row", { name: /Milk 1 L/ }));
    expect(milk.getByText("10")).toBeTruthy();
    expect(milk.getByText("7")).toBeTruthy();
    expect(milk.getByText("Damage")).toBeTruthy();
    expect(screen.getByText("What it found")).toBeTruthy();
  });

  it("an uncounted row says 'not counted' — never zero — and is not part of what was found", () => {
    renderDetail(base());
    expect(within(screen.getByRole("row", { name: /Salt/ })).getByText("not counted")).toBeTruthy();
  });

  it("a blind count shows only what was counted: no books figure, difference, worth or summary", () => {
    const blind = base({
      bookQuantityVisible: false,
      lines: base().lines.map((l) => ({
        ...l,
        expectedQuantity: null,
        variance: null,
        varianceValue: null,
      })) as never,
    });
    renderDetail(blind);
    expect(screen.queryByText("Books said")).toBeNull();
    expect(screen.queryByText("Difference")).toBeNull();
    expect(screen.queryByText("Worth")).toBeNull();
    expect(screen.queryByText("What it found")).toBeNull();
    expect(within(screen.getByRole("row", { name: /Milk 1 L/ })).getByText("7")).toBeTruthy();
  });

  it("offers no sheet and no actions once it is posted", () => {
    renderDetail(base());
    expect(screen.queryByRole("button", { name: "Save sheet" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Post count" })).toBeNull();
  });
});
