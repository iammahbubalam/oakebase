import { QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { testQueryClient } from "@test/query-client";
import { productFormDefaults } from "../schemas";
import { ProductForm } from "./product-form.client";

const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh: vi.fn(), back: vi.fn() }) }));
const POST = vi.fn();
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { POST: (...a: unknown[]) => POST(...a), PUT: (...a: unknown[]) => PUT(...a) },
    unwrap: dataOrThrow,
  };
});

const options = {
  units: [{ id: "u1", code: "PCS", name: "Piece", active: true }],
  categories: [],
  taxCodes: [],
};
const fail = (status: number, body: object) => ({ error: body, response: new Response(null, { status }) });
const ok = (data: object) => ({ data, response: new Response(null, { status: 200 }) });

function renderForm(edit = false) {
  render(
    <QueryClientProvider client={testQueryClient()}>
      <ProductForm
        organizationId="o1"
        orgSlug="demo"
        options={options}
        defaults={
          edit
            ? { ...productFormDefaults(), code: "MILK", name: "Milk", baseUomId: "u1", brand: "Old" }
            : productFormDefaults()
        }
        product={
          edit ? { id: "p1", code: "MILK", version: 3, parentProductId: null, attributes: {} } : undefined
        }
      />
    </QueryClientProvider>,
  );
}
const fill = (name: string, value: string) =>
  fireEvent.change(document.querySelector(`[name="${name}"]`)!, { target: { value } });

describe("ProductForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    PUT.mockReset();
  });

  it("a duplicate code lands under Code, with focus there", async () => {
    POST.mockResolvedValue(
      fail(409, { code: "PRODUCT.CODE_TAKEN", message: "product code MILK is already used" }),
    );
    renderForm();
    fill("code", "MILK");
    fill("name", "Milk");
    fill("baseUomId", "u1");
    fireEvent.click(screen.getByRole("button", { name: "Create product" }));
    expect(
      await screen.findByText("Another product in this organization already uses this code."),
    ).toBeTruthy();
    expect(document.activeElement?.getAttribute("name")).toBe("code");
    expect(POST.mock.calls[0]?.[1].params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
  });

  it("a backend validation error names the field it is about", async () => {
    POST.mockResolvedValue(
      fail(400, {
        code: "COMMON.VALIDATION_FAILED",
        details: [{ field: "barcode", issue: "size must be between 0 and 64" }],
      }),
    );
    renderForm();
    fill("code", "X1");
    fill("name", "X");
    fill("baseUomId", "u1");
    fireEvent.click(screen.getByRole("button", { name: "Create product" }));
    expect(await screen.findByText("Size must be between 0 and 64.")).toBeTruthy();
  });

  it("disables Save while saving, then goes to the new product", async () => {
    let resolve: (v: unknown) => void = () => undefined;
    POST.mockReturnValue(new Promise((r) => (resolve = r)));
    renderForm();
    fill("code", "X1");
    fill("name", "X");
    fill("baseUomId", "u1");
    fireEvent.click(screen.getByRole("button", { name: "Create product" }));
    await waitFor(() => expect(screen.getByRole("button", { name: /Create product/ })).toBeDisabled());
    resolve(ok({ id: "new-id" }));
    await waitFor(() => expect(push).toHaveBeenCalledWith("/demo/catalog/products/new-id"));
  });

  it("edit: a 412 keeps the user's input and shows the stale banner; If-Match carries the version", async () => {
    PUT.mockResolvedValue(fail(412, { code: "COMMON.VERSION_CONFLICT" }));
    renderForm(true);
    fill("brand", "Milk Vita");
    fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
    expect((await screen.findByRole("alert")).textContent).toContain("Someone else changed this product");
    expect((document.querySelector('[name="brand"]') as HTMLInputElement).value).toBe("Milk Vita");
    expect(PUT.mock.calls[0]?.[1].params.header["If-Match"]).toBe('"3"');
    expect(Object.keys(PUT.mock.calls[0]?.[1].body)).toHaveLength(16);
  });

  it("the code is shown, not editable, when editing", () => {
    renderForm(true);
    expect(document.querySelector('[name="code"]')).toBeNull();
    expect(screen.getByText("MILK")).toBeTruthy();
    expect(ApiError).toBeDefined();
  });
});
