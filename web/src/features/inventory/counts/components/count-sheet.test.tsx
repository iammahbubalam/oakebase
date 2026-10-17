import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { fakeProductsGet } from "@test/fake-products";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { StockCount } from "../mappers";
import { CountSheet } from "./count-sheet.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn() }) }));
const success = vi.fn();
const message = vi.fn();
vi.mock("sonner", () => ({
  toast: {
    success: (m: string) => success(m),
    error: vi.fn(),
    info: vi.fn(),
    message: (m: string) => message(m),
  },
}));
const POST = vi.fn();
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      POST: (...a: unknown[]) => POST(...a),
      PUT: (...a: unknown[]) => PUT(...a),
      GET: (...a: unknown[]) =>
        fakeProductsGet(a[0], a[1]) ??
        Promise.resolve({
          data: { items: [], nextCursor: null },
          response: new Response(null, { status: 200 }),
        }),
    },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const line = (over: Partial<StockCount["lines"][number]> = {}): StockCount["lines"][number] =>
  ({
    id: "l1",
    lineNo: 1,
    productId: "p-1",
    productCode: "MILK",
    productName: "Milk 1 L",
    batchId: null,
    countedQuantity: null,
    unitCost: null,
    reason: null,
    expectedQuantity: "10.000000",
    variance: null,
    varianceValue: null,
    ...over,
  }) as StockCount["lines"][number];
const count = (over: Partial<StockCount> = {}): StockCount => ({
  id: "c-1",
  organizationId: "org-1",
  countNo: "CNT-1",
  location: { id: "shop", code: "GUL", name: "Gulshan shop" },
  orgUnitId: null,
  status: "DRAFT",
  occurredAt: "2026-10-16T08:00:00Z",
  memo: null,
  postedAt: null,
  postedBy: null,
  bookQuantityVisible: true,
  version: 3,
  lineCount: 2,
  lines: [
    line(),
    line({
      id: "l2",
      lineNo: 2,
      productId: "p-2",
      productCode: "GHEE",
      productName: "Ghee 500 g",
      expectedQuantity: "4.000000",
    }),
  ],
  ...over,
});

const renderSheet = (over: Partial<React.ComponentProps<typeof CountSheet>> = {}) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <CountSheet
        organizationId="org-1"
        count={count()}
        batchLabels={new Map()}
        canPost
        canCancel
        {...over}
      />
    </QueryClientProvider>,
  );
const counted = (name: string) => screen.getByLabelText(`Counted: ${name}`) as HTMLInputElement;
const typeCount = (name: string, value: string) => fireEvent.change(counted(name), { target: { value } });

describe("CountSheet — counting", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("an uncounted row says so; counted minus what the books held is shown as short, over or matching", () => {
    renderSheet();
    expect(screen.getAllByText("not counted")).toHaveLength(2); // placeholder-free text in the difference column
    typeCount("Milk 1 L", "7");
    expect(screen.getByText("3 short")).toBeTruthy(); // the size of the shortage, not a signed number
    typeCount("Milk 1 L", "12");
    expect(screen.getByText(/\+2 over/)).toBeTruthy();
    typeCount("Milk 1 L", "10");
    expect(screen.getByText("matches")).toBeTruthy();
  });

  it("zero is a count (none found), not the same as blank", () => {
    renderSheet();
    typeCount("Milk 1 L", "0");
    expect(screen.getByText("10 short")).toBeTruthy();
    expect(screen.getAllByText("not counted")).toHaveLength(1); // only the other row
  });

  it("asks why only when a row is short — an over or a match needs no reason", () => {
    renderSheet();
    expect(screen.queryByLabelText("Reason: Milk 1 L")).toBeNull();
    typeCount("Milk 1 L", "7");
    expect(screen.getByLabelText("Reason: Milk 1 L")).toBeTruthy();
    typeCount("Milk 1 L", "12");
    expect(screen.queryByLabelText("Reason: Milk 1 L")).toBeNull();
  });
});

describe("CountSheet — a blind count", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });
  const blind = count({
    bookQuantityVisible: false,
    lines: [
      line({ expectedQuantity: null }),
      line({ id: "l2", lineNo: 2, productId: "p-2", productName: "Ghee 500 g", expectedQuantity: null }),
    ],
  });

  it("shows no 'should be' column and no difference, and says why", () => {
    renderSheet({ count: blind, canPost: false });
    expect(screen.queryByText("Books say")).toBeNull();
    expect(screen.queryByText("Difference")).toBeNull();
    expect(screen.getByText(/Blind count/)).toBeTruthy();
    typeCount("Milk 1 L", "7");
    expect(screen.queryByText(/\d short/)).toBeNull();
    expect(screen.queryByText(/\+\d+ over/)).toBeNull();
  });

  it("cannot be posted by the counter — only saved — and any counted row may carry a reason (the person cannot tell if it is short)", () => {
    renderSheet({ count: blind, canPost: false });
    expect(screen.queryByRole("button", { name: "Post count" })).toBeNull();
    typeCount("Milk 1 L", "7");
    expect(screen.getByLabelText("Reason: Milk 1 L")).toBeTruthy();
  });
});

describe("CountSheet — saving, posting, cancelling", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("saves the whole sheet with the version shown as If-Match; a blank row stays uncounted", async () => {
    PUT.mockResolvedValue(ok({}));
    renderSheet();
    typeCount("Milk 1 L", "7");
    fireEvent.click(screen.getByRole("button", { name: "Save sheet" }));
    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/stock-counts/{id}/lines");
    expect(init.params.header["If-Match"]).toBe('"3"');
    expect(init.body.lines).toHaveLength(2);
    expect(init.body.lines[0]).toMatchObject({ productId: "p-1", countedQuantity: "7.000000" });
    expect(init.body.lines[1].countedQuantity).toBeUndefined();
    await waitFor(() => expect(success).toHaveBeenCalledWith("Sheet saved"));
  });

  it("Post is not offered while there are unsaved changes or nothing is counted yet", () => {
    renderSheet();
    expect((screen.getByRole("button", { name: "Post count" }) as HTMLButtonElement).disabled).toBe(true); // nothing counted yet
    cleanup();
    renderSheet({
      count: count({
        lines: [
          line({ countedQuantity: "7.000000" }),
          line({ id: "l2", lineNo: 2, productId: "p-2", productName: "Ghee 500 g" }),
        ],
      }),
    });
    expect((screen.getByRole("button", { name: "Post count" }) as HTMLButtonElement).disabled).toBe(false);
    typeCount("Milk 1 L", "8");
    expect((screen.getByRole("button", { name: "Post count" }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText(/Unsaved changes/)).toBeTruthy();
  });

  const saved = () =>
    count({
      lines: [
        line({ countedQuantity: "7.000000" }),
        line({ id: "l2", lineNo: 2, productId: "p-2", productName: "Ghee 500 g" }),
      ],
    });

  it("posting asks first, then posts once with an Idempotency-Key", async () => {
    POST.mockResolvedValue(ok({}));
    renderSheet({ count: saved() });
    fireEvent.click(screen.getByRole("button", { name: "Post count" }));
    expect(await screen.findByText(/A posted count cannot be changed/)).toBeTruthy();
    const dialog = screen.getByRole("alertdialog");
    fireEvent.click(within(dialog).getByRole("button", { name: "Post count" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/stock-counts/{id}/post");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    await waitFor(() => expect(success).toHaveBeenCalledWith("CNT-1 posted"));
  });

  it("the unit cost column appears only once the server says a line needs one", async () => {
    POST.mockResolvedValue(
      refused(422, {
        code: "INVENTORY.COUNT_UNIT_COST_REQUIRED",
        message: "More was found than the books hold…",
        correlationId: "c",
      }),
    );
    renderSheet({ count: saved() });
    expect(screen.queryByText("Unit cost")).toBeNull();
    fireEvent.click(screen.getByRole("button", { name: "Post count" }));
    fireEvent.click(
      within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Post count" }),
    );
    await waitFor(() => expect(screen.getByLabelText("Unit cost: Milk 1 L")).toBeTruthy());
  });

  it("someone posted it first: one calm notice and a redraw", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "INVENTORY.COUNT_NOT_DRAFT", message: "x", correlationId: "c" }),
    );
    renderSheet({ count: saved() });
    fireEvent.click(screen.getByRole("button", { name: "Post count" }));
    fireEvent.click(
      within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Post count" }),
    );
    await waitFor(() =>
      expect(message).toHaveBeenCalledWith("Someone already acted on this. The page was refreshed."),
    );
    expect(refresh).toHaveBeenCalled();
  });

  it("cancelling asks, then ends the count", async () => {
    POST.mockResolvedValue(ok({}));
    renderSheet();
    fireEvent.click(screen.getByRole("button", { name: "Cancel count" }));
    fireEvent.click(
      within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Cancel count" }),
    );
    await waitFor(() =>
      expect(POST).toHaveBeenCalledWith("/api/v1/stock-counts/{id}/cancel", expect.anything()),
    );
    await waitFor(() => expect(success).toHaveBeenCalledWith("CNT-1 cancelled"));
  });

  it("someone else saved the sheet meanwhile: the warning shows and what was typed stays", async () => {
    PUT.mockResolvedValue(
      refused(412, { code: "COMMON.VERSION_CONFLICT", message: "x", correlationId: "c" }),
    );
    renderSheet();
    typeCount("Milk 1 L", "7");
    fireEvent.click(screen.getByRole("button", { name: "Save sheet" }));
    expect(await screen.findByText(/Someone else changed this count/)).toBeTruthy();
    expect(counted("Milk 1 L").value).toBe("7");
  });
});

describe("CountSheet — adding a product", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("adds a row for the chosen product, not counted yet; a product already on the sheet is refused on saving", async () => {
    renderSheet();
    const choose = async (code: string) => {
      const box = screen.getByRole("combobox", { name: "Add a product" }) as HTMLInputElement;
      fireEvent.change(box, { target: { value: code } });
      fireEvent.blur(box);
      await waitFor(() => expect(box.value).toMatch(/ — /)); // chosen, as found by the server
      fireEvent.click(screen.getByRole("button", { name: "Add to sheet" }));
    };
    await choose("SALT-1");
    expect(await screen.findByLabelText("Counted: Salt 1 kg")).toBeTruthy();
    await choose("GHEE-500"); // already on the sheet (line 2)
    fireEvent.click(screen.getByRole("button", { name: "Save sheet" }));
    expect(await screen.findByText("This product is already on the sheet.")).toBeTruthy();
    expect(PUT).not.toHaveBeenCalled();
  });
});
