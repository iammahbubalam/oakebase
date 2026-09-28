import { QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { makeQueryClient } from "@/data/query/client";
import { ProductPrice } from "./product-price";
import { ProductStatusButton } from "./product-status-button.client";
import { AddConversionForm } from "./add-conversion-form.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push: vi.fn(), back: vi.fn() }) }));
const info = vi.fn();
vi.mock("sonner", () => ({ toast: { info: (m: string) => info(m), success: vi.fn(), error: vi.fn() } }));
const POST = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { POST: (...a: unknown[]) => POST(...a), PUT: vi.fn(), DELETE: vi.fn() },
    unwrap: dataOrThrow,
  };
});
const fail = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });
const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={makeQueryClient()}>{ui}</QueryClientProvider>);

describe("product sections", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
  });

  it("no price is a normal state with a Set price action", () => {
    wrap(<ProductPrice organizationId="o1" productId="p1" price={null} currency="BDT" canManage />);
    expect(screen.getByText("No price set.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Set price" })).toBeTruthy();
  });

  it("a price is shown formatted, read-only without PRICE_MANAGE", () => {
    wrap(
      <ProductPrice
        organizationId="o1"
        productId="p1"
        price={{ amount: "75.5000", version: 0 }}
        currency="BDT"
        canManage={false}
      />,
    );
    expect(screen.getByText("৳75.50")).toBeTruthy();
    expect(screen.queryByRole("button")).toBeNull();
  });

  it("archiving what another tab already archived refreshes and says so", async () => {
    POST.mockResolvedValue(fail(409, { code: "COMMON.ALREADY_ARCHIVED" }));
    wrap(
      <ProductStatusButton
        organizationId="o1"
        product={{ id: "p1", code: "MILK", name: "Milk", archived: false }}
      />,
    );
    fireEvent.click(screen.getByRole("button", { name: "Archive" }));
    fireEvent.click(await screen.findByRole("button", { name: "Archive product" }));
    await vi.waitFor(() => expect(info).toHaveBeenCalledWith("It was already archived."));
    expect(refresh).toHaveBeenCalled();
  });

  it("a duplicate conversion says so in the form", async () => {
    POST.mockResolvedValue(fail(409, { code: "PRODUCT.CONVERSION_EXISTS" }));
    wrap(
      <AddConversionForm
        productId="p1"
        baseUomId="u1"
        units={[
          { id: "u1", code: "PCS", name: "Piece", active: true },
          { id: "u2", code: "CRATE", name: "Crate", active: true },
        ]}
      />,
    );
    fireEvent.change(document.querySelector('[name="fromUomId"]')!, { target: { value: "u2" } });
    fireEvent.change(document.querySelector('[name="factor"]')!, { target: { value: "24" } });
    fireEvent.click(screen.getByRole("button", { name: "Add conversion" }));
    expect(
      await screen.findByText("This product already has a conversion between these two units."),
    ).toBeTruthy();
  });
});
