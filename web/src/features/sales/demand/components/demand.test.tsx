import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Demand } from "../mappers";
import { DemandTable } from "./demand-table";
import { PrepareDrafts } from "./prepare-drafts.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn() }) }));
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
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const uom = { id: "u", code: "L", name: "Litre" };
const milk = { id: "p-1", code: "MILK-1L", name: "Fresh milk" };
const ghee = { id: "p-2", code: "GHEE-500", name: "Ghee" };
const gulshan = { id: "gul", code: "GUL", name: "Gulshan shop" };
const demand: Pick<Demand, "rows" | "totals"> = {
  rows: [
    {
      location: gulshan,
      product: milk,
      baseUom: uom,
      subscription: "340.0000",
      drafted: "20.0000",
      committed: "40.0000",
      needsStock: "360.0000",
      available: "240.0000",
      shortfall: "120.0000",
    },
    {
      location: gulshan,
      product: ghee,
      baseUom: uom,
      subscription: "5.0000",
      drafted: "0.0000",
      committed: "0.0000",
      needsStock: "5.0000",
      available: "50.0000",
      shortfall: "0.0000",
    },
  ],
  totals: [
    {
      product: milk,
      baseUom: uom,
      subscription: "340.0000",
      drafted: "20.0000",
      committed: "40.0000",
      needsStock: "360.0000",
      shortfall: "120.0000",
    },
    {
      product: ghee,
      baseUom: uom,
      subscription: "5.0000",
      drafted: "0.0000",
      committed: "0.0000",
      needsStock: "5.0000",
      shortfall: "0.0000",
    },
  ],
};

describe("DemandTable", () => {
  afterEach(cleanup);

  it("says what each product needs in all, then place by place with the shelf, and names every shortfall in words", () => {
    render(<DemandTable demand={demand} />);
    const totals = screen.getByRole("region", { name: "By product — all places" });
    expect(within(totals).getByText("Fresh milk")).toBeTruthy();
    expect(within(totals).getByText("Short 120 L")).toBeTruthy(); // a word and a unit, not just a colour
    const place = screen.getByRole("region", { name: /Gulshan shop/ });
    expect(within(place).getByText("1 product short")).toBeTruthy();
    expect(within(place).getByText("On the shelf")).toBeTruthy();
    expect(within(place).getAllByText("Short 120 L")).toHaveLength(1);
    expect(within(place).getByText("240 L")).toBeTruthy();
  });

  it("a product that is not short shows a dash, not a zero shortfall", () => {
    render(<DemandTable demand={{ rows: [demand.rows[1]!], totals: [demand.totals[1]!] }} />);
    expect(screen.queryByText(/^Short \d/)).toBeNull();
    expect(screen.queryByText(/product short/)).toBeNull();
  });
});

describe("PrepareDrafts", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  const ids = (n: number) => Array.from({ length: n }, (_, i) => `t-${i}`);
  const renderIt = (templateIds: string[]) =>
    render(
      <QueryClientProvider client={testQueryClient()}>
        <PrepareDrafts organizationId="org-1" date="2026-10-18" templateIds={templateIds} />
      </QueryClientProvider>,
    );

  it("offers nothing when nothing is waiting to be prepared", () => {
    renderIt([]);
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("asks first, saying a draft reserves nothing; then prepares in calls of 200, each its own intent, and says the total", async () => {
    POST.mockImplementation(async (_path: string, init: { body: { templateIds: string[] } }) =>
      ok({ orders: init.body.templateIds.map((t) => ({ id: `so-${t}` })) }),
    );
    renderIt(ids(201));
    fireEvent.click(screen.getByRole("button", { name: "Prepare 201 draft orders" }));
    expect(await screen.findByText(/reserves no stock and checks no credit/)).toBeTruthy();
    expect(POST).not.toHaveBeenCalled();
    fireEvent.click(
      within(screen.getByRole("alertdialog")).getByRole("button", { name: "Prepare 201 draft orders" }),
    );
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(2));
    expect(POST.mock.calls.map((c) => c[1].body.templateIds.length)).toEqual([200, 1]);
    expect(POST.mock.calls.every((c) => c[1].body.date === "2026-10-18")).toBe(true);
    const keys = POST.mock.calls.map((c) => c[1].params.header["Idempotency-Key"]);
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}-0$/);
    expect(keys[1]).toBe(keys[0].replace(/-0$/, "-1")); // one press, one key; each call has its own, derived from it
    await waitFor(() => expect(success).toHaveBeenCalledWith("201 draft orders prepared"));
  });

  it("a failed call stays in the dialog and the next batch is not sent", async () => {
    POST.mockResolvedValueOnce(ok({ orders: ids(200).map((id) => ({ id })) })).mockResolvedValueOnce(
      refused(500, { code: "COMMON.UNEXPECTED", message: "x", correlationId: "c" }),
    );
    renderIt(ids(450));
    fireEvent.click(screen.getByRole("button", { name: "Prepare 450 draft orders" }));
    fireEvent.click(
      within(await screen.findByRole("alertdialog")).getByRole("button", {
        name: "Prepare 450 draft orders",
      }),
    );
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(2));
    expect(await within(screen.getByRole("alertdialog")).findByRole("alert")).toBeTruthy();
    expect(POST).toHaveBeenCalledTimes(2); // the third batch never went out
    expect(refresh).toHaveBeenCalled(); // the first batch is real: the page is redrawn to show it
    expect(success).not.toHaveBeenCalled();
  });
});
