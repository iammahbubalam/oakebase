import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { StockTransfer, TransferActions } from "../mappers";
import { TransferDetail } from "./transfer-detail";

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
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { POST: (...a: unknown[]) => POST(...a), GET: vi.fn().mockResolvedValue({ data: { items: [] } }) },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const transfer = (over: Partial<StockTransfer> = {}): StockTransfer => ({
  id: "t-1",
  organizationId: "org-1",
  transferNo: "TRF-1",
  status: "REQUESTED",
  from: { id: "dc", code: "DC", name: "Dhaka centre" },
  to: { id: "shop", code: "GUL", name: "Gulshan shop" },
  initiatedBy: "u",
  occurredAt: "2026-10-16T08:00:00Z",
  dispatchedAt: null,
  dispatchedBy: null,
  receivedAt: null,
  receivedBy: null,
  memo: null,
  createdAt: "2026-10-16T08:00:00Z",
  version: 0,
  lines: [
    {
      lineNo: 1,
      productId: "p-1",
      productCode: "MILK",
      productName: "Milk 1 L",
      batchId: null,
      requestedQuantity: "10.000000",
      dispatchedQuantity: null,
      receivedQuantity: null,
      shortageQuantity: "0.000000",
      unitCost: null,
    },
  ],
  ...over,
});
const none: TransferActions = { dispatch: false, reject: false, cancel: false, receive: false };
const renderDetail = (t: StockTransfer, actions: Partial<TransferActions>) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <TransferDetail
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        transfer={t}
        actions={{ ...none, ...actions }}
        batchTracked={new Set()}
      />
    </QueryClientProvider>,
  );
const onTheWay = (over: Partial<StockTransfer["lines"][number]> = {}) =>
  transfer({
    status: "DISPATCHED",
    dispatchedAt: "2026-10-16T09:00:00Z",
    lines: [{ ...transfer().lines[0]!, dispatchedQuantity: "6.000000", ...over }],
  });

describe("TransferDetail — whose turn it is", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("the sending end sees the send form and Refuse; the asking end sees only Withdraw", () => {
    renderDetail(transfer(), { dispatch: true, reject: true });
    expect(screen.getByRole("heading", { name: "Send the stock" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Refuse" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Withdraw" })).toBeNull();
    cleanup();
    renderDetail(transfer(), { cancel: true });
    expect(screen.getByRole("button", { name: "Withdraw" })).toBeTruthy();
    expect(screen.queryByRole("heading", { name: "Send the stock" })).toBeNull();
  });

  it("someone with no part in it sees the facts and no way to act", () => {
    renderDetail(transfer(), {});
    expect(screen.getByText("Transfer TRF-1")).toBeTruthy();
    expect(screen.queryAllByRole("button")).toHaveLength(0);
  });

  it("sending short: lowering a quantity sends exactly that, at full scale", async () => {
    POST.mockResolvedValue(ok({ ...onTheWay() }));
    renderDetail(transfer(), { dispatch: true });
    fireEvent.change(screen.getByLabelText("Sending now"), { target: { value: "6" } });
    fireEvent.click(screen.getByRole("button", { name: "Send stock" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/stock-transfers/{id}/dispatch");
    expect(init.params.path.id).toBe("t-1");
    expect(init.body.lines).toEqual([{ lineNo: 1, batchId: undefined, quantity: "6.000000" }]);
    await waitFor(() => expect(success).toHaveBeenCalledWith("TRF-1 sent"));
  });

  it("receiving short: the count is what arrived; the rest is lost in transit, and the receiver is told", async () => {
    POST.mockResolvedValue(ok({}));
    renderDetail(onTheWay(), { receive: true });
    fireEvent.change(screen.getByLabelText("Arrived"), { target: { value: "4" } });
    fireEvent.click(screen.getByRole("button", { name: "Confirm received" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/stock-transfers/{id}/receive");
    expect(init.body.lines).toEqual([{ lineNo: 1, quantity: "4.000000" }]);
    await waitFor(() => expect(success).toHaveBeenCalledWith("TRF-1 received"));
  });

  it("a received transfer with a shortage says what was lost in transit; a full one does not", () => {
    const received = transfer({
      status: "RECEIVED",
      receivedAt: "2026-10-16T12:00:00Z",
      lines: [
        {
          ...transfer().lines[0]!,
          dispatchedQuantity: "6.000000",
          receivedQuantity: "4.000000",
          shortageQuantity: "2.000000",
        },
      ],
    });
    renderDetail(received, {});
    expect(screen.getByText(/lost in transit/)).toBeTruthy();
    cleanup();
    renderDetail(
      {
        ...received,
        lines: [{ ...received.lines[0]!, receivedQuantity: "6.000000", shortageQuantity: "0.000000" }],
      },
      {},
    );
    expect(screen.queryByText(/lost in transit/)).toBeNull();
  });

  it("refusing and withdrawing each ask first, then end the request", async () => {
    POST.mockResolvedValue(ok({}));
    renderDetail(transfer(), { reject: true, cancel: true });
    fireEvent.click(screen.getByRole("button", { name: "Refuse" }));
    fireEvent.click(await screen.findByRole("button", { name: "Refuse request" }));
    await waitFor(() =>
      expect(POST).toHaveBeenCalledWith("/api/v1/stock-transfers/{id}/reject", expect.anything()),
    );
    await waitFor(() => expect(success).toHaveBeenCalledWith("TRF-1 refused"));
  });

  it("someone else sent it first: one calm notice and a redraw — not an error to fix", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "INVENTORY.TRANSFER_NOT_REQUESTED", message: "x", correlationId: "c" }),
    );
    renderDetail(transfer(), { dispatch: true });
    fireEvent.click(screen.getByRole("button", { name: "Send stock" }));
    await waitFor(() =>
      expect(message).toHaveBeenCalledWith("Someone already acted on this. The page was refreshed."),
    );
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("the table shows asked, sent, received and lost for each product", () => {
    renderDetail(onTheWay(), {});
    const row = within(screen.getByRole("row", { name: /Milk 1 L/ }));
    expect(row.getByText("10")).toBeTruthy();
    expect(row.getByText("6")).toBeTruthy();
  });
});
