import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PriceLineButton } from "./price-line-button.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { PUT: (...a: unknown[]) => PUT(...a) }, unwrap: dataOrThrow };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const renderButton = (unitPrice: string | null) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <PriceLineButton
        organizationId="org-1"
        orderId="so-1"
        line={{ id: "l-1", lineNo: 2, productName: "Milk 1 L", unitPrice }}
      />
    </QueryClientProvider>,
  );

describe("PriceLineButton", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("sets the price with the line's endpoint and an Idempotency-Key", async () => {
    PUT.mockResolvedValue(ok({ id: "so-1" }));
    renderButton(null);
    fireEvent.click(screen.getByRole("button", { name: "Set price for line 2" }));
    fireEvent.change(await screen.findByLabelText(/^Unit price/), { target: { value: "68.5" } });
    fireEvent.click(screen.getByRole("button", { name: "Save price" }));

    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/sales-orders/{id}/lines/{lineId}/price");
    expect(init.params.path).toEqual({ id: "so-1", lineId: "l-1" });
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toEqual({ unitPrice: "68.5" });
    await waitFor(() => expect(success).toHaveBeenCalledWith("Line 2 priced"));
  });

  it("starts from the current price when changing it, and refuses a bad one without sending", async () => {
    renderButton("70.0000");
    fireEvent.click(screen.getByRole("button", { name: "Change price for line 2" })); // its name says what its text says
    const input = (await screen.findByLabelText(/^Unit price/)) as HTMLInputElement;
    expect(input.value).toBe("70");
    fireEvent.change(input, { target: { value: "abc" } });
    fireEvent.click(screen.getByRole("button", { name: "Save price" }));
    expect(await screen.findByText(/Enter the price per unit/)).toBeTruthy();
    expect(PUT).not.toHaveBeenCalled();
  });

  it("a refusal (the order is no longer a draft) is shown in the dialog", async () => {
    PUT.mockResolvedValue(
      refused(409, { code: "SALES.SALES_ORDER_NOT_DRAFT", message: "x", correlationId: "c-7" }),
    );
    renderButton(null);
    fireEvent.click(screen.getByRole("button", { name: "Set price for line 2" }));
    fireEvent.change(await screen.findByLabelText(/^Unit price/), { target: { value: "10" } });
    fireEvent.click(screen.getByRole("button", { name: "Save price" }));
    await waitFor(() => expect(PUT).toHaveBeenCalled());
    expect(await screen.findByRole("dialog")).toBeTruthy();
    expect(success).not.toHaveBeenCalled();
  });
});
