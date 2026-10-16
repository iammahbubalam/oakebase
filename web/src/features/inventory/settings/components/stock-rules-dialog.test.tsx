import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { StockRulesButton } from "./stock-rules-dialog.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn(), message: vi.fn() },
}));
const GET = vi.fn();
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { GET: (...a: unknown[]) => GET(...a), PUT: (...a: unknown[]) => PUT(...a), POST: vi.fn() },
    unwrap: dataOrThrow,
  };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const open = () => {
  render(
    <QueryClientProvider client={testQueryClient()}>
      <StockRulesButton organizationId="org-1" place={{ id: "shop", code: "GUL", name: "Gulshan shop" }} />
    </QueryClientProvider>,
  );
  fireEvent.click(screen.getByRole("button", { name: "Stock rules for GUL" }));
};

describe("StockRulesButton", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("reads the rules when it opens and saves them with the version it read as If-Match", async () => {
    GET.mockResolvedValue(ok({ locationId: "shop", allowNegativeStock: false, version: 0 }));
    PUT.mockResolvedValue(ok({ locationId: "shop", allowNegativeStock: true, version: 1 }));
    open();
    const box = (await screen.findByLabelText(/^Allow negative stock/)) as HTMLInputElement;
    expect(box.checked).toBe(false);
    fireEvent.click(box);
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(PUT).toHaveBeenCalledTimes(1));
    const [path, init] = PUT.mock.calls[0]!;
    expect(path).toBe("/api/v1/inventory/locations/{locationId}/settings");
    expect(init.params.path.locationId).toBe("shop");
    expect(init.params.header["If-Match"]).toBe('"0"'); // never saved before: the first version
    expect(init.body).toEqual({ allowNegativeStock: true });
    await waitFor(() => expect(success).toHaveBeenCalledWith("Stock rules saved"));
  });

  it("shows the current setting as it is", async () => {
    GET.mockResolvedValue(ok({ locationId: "shop", allowNegativeStock: true, version: 3 }));
    open();
    expect(((await screen.findByLabelText(/^Allow negative stock/)) as HTMLInputElement).checked).toBe(true);
  });

  it("someone else saved first: the warning shows", async () => {
    GET.mockResolvedValue(ok({ locationId: "shop", allowNegativeStock: false, version: 2 }));
    PUT.mockResolvedValue(
      refused(412, { code: "COMMON.VERSION_CONFLICT", message: "x", correlationId: "c" }),
    );
    open();
    fireEvent.click(await screen.findByLabelText(/^Allow negative stock/));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByText(/Someone else changed these rules/)).toBeTruthy();
  });

  it("a read that fails says so instead of showing an empty form", async () => {
    GET.mockResolvedValue(refused(404, { code: "LOCATION.NOT_FOUND", message: "x", correlationId: "c" }));
    open();
    expect(await screen.findByText("Not found, or not available to you.")).toBeTruthy();
    expect(screen.queryByLabelText(/^Allow negative stock/)).toBeNull();
  });
});
