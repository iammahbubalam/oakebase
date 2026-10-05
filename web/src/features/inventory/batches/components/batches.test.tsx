import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { prefetchCursorList } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { batchesKeys } from "../keys";
import type { BatchRow } from "../mappers";
import { BatchForm } from "./batch-form.client";
import { ProductBatches } from "./product-batches";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn(), back: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() },
}));

const POST = vi.fn();

vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      GET: vi.fn(),
      POST: (...a: unknown[]) => POST(...a),
      PUT: vi.fn(),
      DELETE: vi.fn(),
    },
    unwrap: dataOrThrow,
  };
});

const reply = (status: number, body: object) =>
  status < 300
    ? { data: body, response: new Response(null, { status }) }
    : { error: body, response: new Response(null, { status }) };

const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={testQueryClient()}>{ui}</QueryClientProvider>);

const sampleBatch: BatchRow = {
  id: "b-1",
  productId: "p-1",
  batchNo: "LOT-100",
  manufacturedOn: "2026-01-01",
  expiresOn: "2026-12-31",
  status: "ACTIVE",
  version: 1,
};

describe("ProductBatches", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    success.mockReset();
  });

  it("renders batch row with batch number and dates", async () => {
    const state = await prefetched((client) =>
      prefetchCursorList(client, batchesKeys.list("o1", "p-1", false), async () => ({
        items: [sampleBatch],
        nextCursor: null,
      })),
    );
    wrap(<ProductBatches organizationId="o1" productId="p-1" state={state} canAdjust={true} />);
    expect(screen.getByText("LOT-100")).toBeTruthy();
    expect(screen.getByText("2026-01-01")).toBeTruthy();
    expect(screen.getByText("2026-12-31")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Block" })).toBeTruthy();
  });

  it("blocking a batch sends POST request", async () => {
    POST.mockResolvedValue(reply(200, { id: "b-1", status: "BLOCKED" }));
    const state = await prefetched((client) =>
      prefetchCursorList(client, batchesKeys.list("o1", "p-1", false), async () => ({
        items: [sampleBatch],
        nextCursor: null,
      })),
    );
    wrap(<ProductBatches organizationId="o1" productId="p-1" state={state} canAdjust={true} />);

    fireEvent.click(screen.getByRole("button", { name: "Block" }));
    expect(await screen.findByText("Block batch LOT-100?")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Block batch" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/inventory/batches/{id}/block");
    expect(init.params.path).toEqual({ id: "b-1" });
    expect(success).toHaveBeenCalledWith("Batch LOT-100 blocked");
  });
});

describe("BatchForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    success.mockReset();
  });

  it("creates a new batch", async () => {
    POST.mockResolvedValue(reply(201, { id: "b-2", batchNo: "LOT-200" }));
    const onDone = vi.fn();
    wrap(<BatchForm organizationId="o1" productId="p-1" onDone={onDone} />);

    fireEvent.change(screen.getByLabelText(/^Batch number/), { target: { value: "lot-200" } });
    fireEvent.change(screen.getByLabelText(/^Manufacture date/), { target: { value: "2026-02-01" } });
    fireEvent.change(screen.getByLabelText(/^Expiry date/), { target: { value: "2027-02-01" } });

    fireEvent.click(screen.getByRole("button", { name: "Create batch" }));

    await waitFor(() => expect(POST).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/inventory/batches");
    expect(init.body).toEqual({
      productId: "p-1",
      batchNo: "LOT-200",
      manufacturedOn: "2026-02-01",
      expiresOn: "2027-02-01",
    });
    expect(success).toHaveBeenCalledWith("Batch created");
    expect(onDone).toHaveBeenCalled();
  });
});
