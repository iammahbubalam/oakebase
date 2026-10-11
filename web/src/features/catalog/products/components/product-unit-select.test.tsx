import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ProductUnitSelect } from "./product-unit-select.client";

const GET = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { GET: (...a: unknown[]) => GET(...a) }, unwrap: dataOrThrow };
});
const reply = (data: unknown) => ({ data, response: new Response(null, { status: 200 }) });
const units = [
  { id: "u-pcs", code: "PCS" },
  { id: "u-case", code: "CASE" },
];

const renderSelect = (value = "", onChange = vi.fn()) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <ProductUnitSelect
        organizationId="org-1"
        productId="p-1"
        baseUomId="u-pcs"
        units={units}
        value={value}
        onChange={onChange}
      />
    </QueryClientProvider>,
  );

describe("ProductUnitSelect", () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("a product without conversions shows its base unit as text, not a choice", async () => {
    GET.mockResolvedValue(reply([]));
    renderSelect();
    expect(await screen.findByText("PCS")).toBeTruthy();
    expect(screen.queryByRole("combobox")).toBeNull();
    expect(GET.mock.calls[0]![1].params.path).toEqual({ productId: "p-1" });
  });

  it("a product with a conversion offers its base unit first and the other unit", async () => {
    GET.mockResolvedValue(
      reply([{ id: "c-1", productId: "p-1", fromUomId: "u-case", toUomId: "u-pcs", factor: "12" }]),
    );
    renderSelect();
    const select = (await screen.findByRole("combobox", { name: "Unit" })) as HTMLSelectElement;
    expect([...select.options].map((o) => o.textContent)).toEqual(["PCS", "CASE"]);
    expect(select.value).toBe("u-pcs"); // an untouched line means the base unit
  });

  it("choosing the other unit reports its id; choosing the base unit again reports '' (the base unit)", async () => {
    GET.mockResolvedValue(
      reply([{ id: "c-1", productId: "p-1", fromUomId: "u-case", toUomId: "u-pcs", factor: "12" }]),
    );
    const onChange = vi.fn();
    renderSelect("", onChange);
    const select = await screen.findByRole("combobox", { name: "Unit" });
    fireEvent.change(select, { target: { value: "u-case" } });
    expect(onChange).toHaveBeenLastCalledWith("u-case");
    fireEvent.change(select, { target: { value: "u-pcs" } });
    expect(onChange).toHaveBeenLastCalledWith("");
  });

  it("a failed read leaves the line usable in the base unit instead of breaking the form", async () => {
    GET.mockResolvedValue({
      error: { code: "COMMON.INTERNAL", message: "x" },
      response: new Response(null, { status: 500 }),
    });
    renderSelect();
    await waitFor(() => expect(GET).toHaveBeenCalled());
    expect(await screen.findByText("PCS")).toBeTruthy();
  });
});
