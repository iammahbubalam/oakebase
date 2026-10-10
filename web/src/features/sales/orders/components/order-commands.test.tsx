import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { SOStatus } from "../mappers";
import { OrderCommands } from "./order-commands.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));

const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a), GET: vi.fn() }, unwrap: dataOrThrow };
});

const ok = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

function renderCommands(
  status: SOStatus,
  rights: { canConfirm?: boolean; canManage?: boolean; unpricedLines?: number[] } = {},
) {
  return render(
    <QueryClientProvider client={testQueryClient()}>
      <OrderCommands
        organizationId="org-1"
        order={{ id: "so-1", orderNo: "SO-000012", status }}
        canConfirm={rights.canConfirm ?? true}
        canManage={rights.canManage ?? true}
        unpricedLines={rights.unpricedLines}
      />
    </QueryClientProvider>,
  );
}

describe("sales order commands", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("a refused Confirm is shown in the dialog and never reported as success (the bug found in the 2026-10-10 audit)", async () => {
    POST.mockResolvedValue(
      refused(409, {
        code: "INVENTORY.INSUFFICIENT_STOCK",
        message: "Not enough stock",
        correlationId: "c-1",
      }),
    );
    renderCommands("DRAFT");
    fireEvent.click(screen.getByRole("button", { name: "Confirm order" }));
    fireEvent.click(await screen.findByRole("button", { name: "Confirm" }));

    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(await screen.findByRole("alertdialog")).toBeTruthy(); // still open, with the reason
    expect(success).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("a successful Confirm sends the command with an Idempotency-Key, says so and refreshes the page", async () => {
    POST.mockResolvedValue(ok({ id: "so-1", status: "CONFIRMED" }));
    renderCommands("DRAFT");
    fireEvent.click(screen.getByRole("button", { name: "Confirm order" }));
    fireEvent.click(await screen.findByRole("button", { name: "Confirm" }));

    await waitFor(() => expect(success).toHaveBeenCalledWith("SO-000012 confirmed"));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/sales-orders/{id}/confirm");
    expect(init.params.path.id).toBe("so-1");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(refresh).toHaveBeenCalled();
  });

  it("Cancel goes to the cancel endpoint", async () => {
    POST.mockResolvedValue(ok({ id: "so-1", status: "CANCELLED" }));
    renderCommands("CONFIRMED");
    fireEvent.click(screen.getByRole("button", { name: "Cancel order" }));
    fireEvent.click(await screen.findByRole("button", { name: "Cancel order", hidden: false }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(POST.mock.calls[0]![0]).toBe("/api/v1/sales-orders/{id}/cancel");
  });

  it.each<[SOStatus, string[]]>([
    ["DRAFT", ["Confirm order", "Cancel order"]],
    ["CONFIRMED", ["Cancel order"]],
    ["PARTIALLY_DELIVERED", ["Close order"]],
    ["DELIVERED", []],
    ["CANCELLED", []],
  ])("%s shows only %j", (status, labels) => {
    renderCommands(status);
    expect(screen.queryAllByRole("button").map((b) => b.textContent)).toEqual(labels);
  });

  it("hides what the user may not do: no SELL → no Confirm; no MANAGE → no Cancel", () => {
    renderCommands("DRAFT", { canConfirm: false, canManage: true });
    expect(screen.queryByRole("button", { name: "Confirm order" })).toBeNull();
    expect(screen.getByRole("button", { name: "Cancel order" })).toBeTruthy();
    cleanup();
    renderCommands("DRAFT", { canConfirm: true, canManage: false });
    expect(screen.getByRole("button", { name: "Confirm order" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Cancel order" })).toBeNull();
  });

  it("an order with an unpriced line cannot be confirmed: the button is disabled, Cancel still works", () => {
    renderCommands("DRAFT", { unpricedLines: [2] });
    expect((screen.getByRole("button", { name: "Confirm order" }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole("button", { name: "Cancel order" }) as HTMLButtonElement).disabled).toBe(false);
  });
});
