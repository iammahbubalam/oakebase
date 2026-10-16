import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CountForm } from "./count-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn(), message: vi.fn() },
}));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a) }, unwrap: dataOrThrow };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const places = [
  { id: "cold", label: "Cold room (COLD)", disabledReason: "isn't set up to hold stock" },
  { id: "shop", label: "Gulshan shop (GUL)" },
];
const renderForm = (over: Partial<React.ComponentProps<typeof CountForm>> = {}) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <CountForm
        organizationId="org-1"
        orgSlug="demo"
        timeZone="Asia/Dhaka"
        places={places}
        prefillAt={["shop"]}
        {...over}
      />
    </QueryClientProvider>,
  );

describe("CountForm", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("lists a place that cannot hold stock disabled with the reason; the only usable place is chosen", () => {
    renderForm();
    const select = screen.getByLabelText(/^Place/) as HTMLSelectElement;
    expect(Array.from(select.options).find((o) => o.value === "cold")?.disabled).toBe(true);
    expect(select.value).toBe("shop");
  });

  it("opens a count that starts from what the books hold, at the zone's instant, and lands on it", async () => {
    POST.mockResolvedValue(ok({ id: "c-1", countNo: "CNT-1" }));
    renderForm();
    fireEvent.change(screen.getByLabelText(/^Counted on/), { target: { value: "2026-10-16T14:00" } });
    fireEvent.click(screen.getByRole("button", { name: "Open count" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/stock-counts");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toMatchObject({
      locationId: "shop",
      prefill: "ALL_STOCKED",
      countedAt: "2026-10-16T08:00:00.000Z",
    });
    await waitFor(() => expect(success).toHaveBeenCalledWith("CNT-1 opened"));
    expect(push).toHaveBeenCalledWith("/demo/inventory/counts/c-1");
  });

  it("without the right to see the books at the place, the sheet can only start empty — and the form says so", async () => {
    POST.mockResolvedValue(ok({ id: "c-2", countNo: "CNT-2" }));
    renderForm({ prefillAt: [] });
    expect((screen.getByLabelText(/^Everything the books hold here/) as HTMLInputElement).disabled).toBe(
      true,
    );
    expect(screen.getByText(/Needs the right to see the books at this place/)).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Open count" }));
    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    expect(POST.mock.calls[0]![1].body.prefill).toBe("NONE");
  });

  it("an empty sheet is a choice; a date too far ahead is refused on the date field", async () => {
    POST.mockResolvedValue(
      refused(422, { code: "COMMON.DATE_TOO_FAR_AHEAD", message: "x", correlationId: "c" }),
    );
    renderForm();
    fireEvent.click(screen.getByLabelText(/^An empty sheet/));
    fireEvent.click(screen.getByRole("button", { name: "Open count" }));
    expect(await screen.findByText("That date is too far ahead. Check the year.")).toBeTruthy();
    expect(POST.mock.calls[0]![1].body.prefill).toBe("NONE");
  });

  it("a place that cannot hold stock (a stale page) is refused on the place field", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "INVENTORY.LOCATION_CANNOT_HOLD_STOCK", message: "x", correlationId: "c" }),
    );
    renderForm();
    fireEvent.click(screen.getByRole("button", { name: "Open count" }));
    expect(await screen.findByText(/not set up to hold stock/)).toBeTruthy();
  });
});
