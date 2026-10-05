import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { prefetchCursorList, type CursorPage } from "@/data/query/cursor-list";
import { prefetched } from "@/data/query/hydrate";
import { customersKeys } from "../keys";
import type { CustomerInteractionRow } from "../mappers";
import { CustomerInteractions } from "./customer-interactions";
import { InteractionForm } from "./interaction-form.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn(), back: vi.fn() }) }));
const success = vi.fn();
const toastError = vi.fn();
vi.mock("sonner", () => ({
  toast: {
    success: (m: string) => success(m),
    error: (m: string) => toastError(m),
    info: vi.fn(),
  },
}));

const GET = vi.fn();
const POST = vi.fn();
const PUT = vi.fn();
const DELETE = vi.fn();

vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      GET: (...a: unknown[]) => GET(...a),
      POST: (...a: unknown[]) => POST(...a),
      PUT: (...a: unknown[]) => PUT(...a),
      DELETE: (...a: unknown[]) => DELETE(...a),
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

async function renderTimelineWith(
  firstPage: CursorPage<CustomerInteractionRow>,
  options: { canManage?: boolean; archived?: boolean } = {},
) {
  const state = await prefetched((client) =>
    prefetchCursorList(client, customersKeys.interactions("o1", "c1"), async () => firstPage),
  );
  return render(
    <QueryClientProvider client={testQueryClient()}>
      <CustomerInteractions
        organizationId="o1"
        customerId="c1"
        timeZone="Asia/Dhaka"
        canManage={options.canManage ?? true}
        archived={options.archived ?? false}
        state={state}
      />
    </QueryClientProvider>,
  );
}

const sampleInteraction: CustomerInteractionRow = {
  id: "int-1",
  customerId: "c1",
  interactionType: "CALL",
  occurredAt: "2026-09-28T08:30:00.000Z",
  notes: "Discussed bulk purchase of jute bags.",
  version: 1,
};

describe("InteractionForm", () => {
  afterEach(() => {
    cleanup();
    GET.mockReset();
    POST.mockReset();
    PUT.mockReset();
    DELETE.mockReset();
    success.mockReset();
  });

  it("creates an interaction with Idempotency-Key and timezone conversion", async () => {
    POST.mockResolvedValue(reply(201, { id: "int-2", interactionType: "VISIT" }));
    const onDone = vi.fn();
    wrap(<InteractionForm organizationId="o1" customerId="c1" timeZone="Asia/Dhaka" onDone={onDone} />);

    fireEvent.change(screen.getByLabelText(/^Interaction type/), { target: { value: "VISIT" } });
    fireEvent.change(screen.getByLabelText(/^Date & time/), { target: { value: "2026-09-28T14:30" } });
    fireEvent.change(screen.getByLabelText(/^Notes/), { target: { value: "Visited client office." } });

    fireEvent.click(screen.getByRole("button", { name: "Log interaction" }));

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/interactions");
    expect(init.params.path).toEqual({ customerId: "c1" });
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toEqual({
      interactionType: "VISIT",
      occurredAt: "2026-09-28T08:30:00.000Z",
      notes: "Visited client office.",
    });
    expect(success).toHaveBeenCalledWith("Interaction logged");
  });

  it("edits an interaction and sends If-Match header", async () => {
    PUT.mockResolvedValue(reply(200, { id: "int-1", version: 2 }));
    const onDone = vi.fn();
    wrap(
      <InteractionForm
        organizationId="o1"
        customerId="c1"
        timeZone="Asia/Dhaka"
        initial={sampleInteraction}
        onDone={onDone}
      />,
    );

    expect(screen.getByLabelText(/^Notes/)).toHaveValue("Discussed bulk purchase of jute bags.");
    fireEvent.change(screen.getByLabelText(/^Notes/), { target: { value: "Agreed on 10% discount." } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/interactions/{interactionId}");
    expect(init.params.path).toEqual({ customerId: "c1", interactionId: "int-1" });
    expect(init.params.header["If-Match"]).toBe('"1"');
    expect(init.body.notes).toBe("Agreed on 10% discount.");
    expect(success).toHaveBeenCalledWith("Interaction saved");
  });

  it("shows stale banner on version conflict (412)", async () => {
    PUT.mockResolvedValue(reply(412, { code: "COMMON.VERSION_CONFLICT" }));
    wrap(
      <InteractionForm
        organizationId="o1"
        customerId="c1"
        timeZone="Asia/Dhaka"
        initial={sampleInteraction}
        onDone={vi.fn()}
      />,
    );

    fireEvent.change(screen.getByLabelText(/^Notes/), { target: { value: "Modified note" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(await screen.findByRole("button", { name: "Close and show the latest" })).toBeTruthy();
  });
});

describe("CustomerInteractions and InteractionsTimeline", () => {
  afterEach(() => {
    cleanup();
    GET.mockReset();
    DELETE.mockReset();
    success.mockReset();
  });

  it("renders empty state when no interactions exist", async () => {
    await renderTimelineWith({ items: [], nextCursor: null });
    expect(screen.getByText("No interactions logged for this customer.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Log interaction" })).toBeTruthy();
  });

  it("renders interaction items with type badge, formatted datetime and notes", async () => {
    await renderTimelineWith({ items: [sampleInteraction], nextCursor: null });
    expect(screen.getByText("Interactions")).toBeTruthy();
    expect(screen.getByText("Call")).toBeTruthy();
    expect(screen.getByText("28 Sep 2026, 14:30")).toBeTruthy();
    expect(screen.getByText("Discussed bulk purchase of jute bags.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Edit interaction" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Delete interaction" })).toBeTruthy();
  });

  it("hides management actions when canManage is false or archived", async () => {
    await renderTimelineWith({ items: [sampleInteraction], nextCursor: null }, { canManage: false });
    expect(screen.queryByRole("button", { name: "Log interaction" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Edit interaction" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Delete interaction" })).toBeNull();
  });

  it("loads the next page when clicking Load more", async () => {
    GET.mockResolvedValue(
      reply(200, {
        items: [
          {
            id: "int-old",
            customerId: "c1",
            interactionType: "EMAIL",
            occurredAt: "2026-09-25T04:00:00.000Z",
            notes: "Sent introductory proposal.",
            version: 1,
          },
        ],
        nextCursor: null,
      }),
    );

    await renderTimelineWith({ items: [sampleInteraction], nextCursor: "opaque-cursor" });
    const loadMoreBtn = screen.getByRole("button", { name: "Load more interactions" });
    expect(loadMoreBtn).toBeTruthy();

    fireEvent.click(loadMoreBtn);
    expect(await screen.findByText("Sent introductory proposal.")).toBeTruthy();
    expect(screen.getByText("Email")).toBeTruthy();
    await waitFor(() => expect(screen.queryByRole("button", { name: /Load more/ })).toBeNull());
  });

  it("deleting interaction triggers confirm dialog and DELETE call", async () => {
    DELETE.mockResolvedValue(reply(204, {}));
    await renderTimelineWith({ items: [sampleInteraction], nextCursor: null });

    fireEvent.click(screen.getByRole("button", { name: "Delete interaction" }));
    expect(await screen.findByText("Delete interaction?")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Delete interaction" }));
    await waitFor(() => expect(DELETE).toHaveBeenCalled());
    const [path, init] = DELETE.mock.calls[0]!;
    expect(path).toBe("/api/v1/customers/{customerId}/interactions/{interactionId}");
    expect(init.params.path).toEqual({ customerId: "c1", interactionId: "int-1" });
    expect(success).toHaveBeenCalledWith("Interaction deleted");
  });
});
