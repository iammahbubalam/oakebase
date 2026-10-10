import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ReverseDeliveryButton } from "./reverse-delivery-button.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({ toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { POST: (...a: unknown[]) => POST(...a) }, unwrap: dataOrThrow };
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 201 }) });
const refused = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });

const renderButton = () =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <ReverseDeliveryButton
        organizationId="org-1"
        deliveryId="d-1"
        deliveryNo="DLV-000003"
        timeZone="Asia/Dhaka"
      />
    </QueryClientProvider>,
  );

describe("ReverseDeliveryButton", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("asks first, with the business date, then sends the reversal as an instant in the organization's zone", async () => {
    POST.mockResolvedValue(ok({ id: "d-2" }));
    renderButton();
    fireEvent.click(screen.getByRole("button", { name: "Reverse" }));
    const date = (await screen.findByLabelText("When did it happen?")) as HTMLInputElement;
    expect(date.value).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
    expect(POST).not.toHaveBeenCalled();
    fireEvent.change(date, { target: { value: "2026-10-10T13:36" } });
    fireEvent.click(screen.getByRole("button", { name: "Reverse delivery" }));

    await waitFor(() => expect(POST).toHaveBeenCalledTimes(1));
    const [path, init] = POST.mock.calls[0]!;
    expect(path).toBe("/api/v1/deliveries/{id}/reverse");
    expect(init.params.path.id).toBe("d-1");
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
    expect(init.body).toEqual({ occurredAt: "2026-10-10T07:36:00.000Z" });
    await waitFor(() => expect(success).toHaveBeenCalledWith("DLV-000003 reversed"));
  });

  it("an already invoiced delivery is refused in the dialog, which stays open", async () => {
    POST.mockResolvedValue(
      refused(409, { code: "SALES.DELIVERY_ALREADY_INVOICED", message: "invoiced", correlationId: "c-5" }),
    );
    renderButton();
    fireEvent.click(screen.getByRole("button", { name: "Reverse" }));
    fireEvent.click(await screen.findByRole("button", { name: "Reverse delivery" }));
    await waitFor(() => expect(POST).toHaveBeenCalled());
    expect(await screen.findByRole("alertdialog")).toBeTruthy();
    expect(success).not.toHaveBeenCalled();
  });
});
