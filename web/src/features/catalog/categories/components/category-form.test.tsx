import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CategoryForm } from "./category-form.client";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));
vi.mock("sonner", () => ({ toast: { success: vi.fn() } }));
const POST = vi.fn();
const PUT = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: { POST: (...a: unknown[]) => POST(...a), PUT: (...a: unknown[]) => PUT(...a) },
    unwrap: dataOrThrow,
  };
});
const reply = (status: number, body: object) =>
  status < 300
    ? { data: body, response: new Response(null, { status }) }
    : { error: body, response: new Response(null, { status }) };

const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={testQueryClient()}>{ui}</QueryClientProvider>);

describe("CategoryForm", () => {
  afterEach(() => {
    cleanup();
    POST.mockReset();
    PUT.mockReset();
  });

  it("creates with an upper-cased code and an Idempotency-Key, then closes", async () => {
    POST.mockResolvedValue(reply(201, { id: "c1", code: "FROZEN" }));
    const onDone = vi.fn();
    wrap(<CategoryForm organizationId="o1" onDone={onDone} />);
    fireEvent.change(screen.getByLabelText(/^Code/), { target: { value: "frozen" } });
    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: "Frozen" } });
    fireEvent.click(screen.getByRole("button", { name: "Create category" }));
    await waitFor(() => expect(onDone).toHaveBeenCalled());
    const [, init] = POST.mock.calls[0]!;
    expect(init.body).toEqual({
      organizationId: "o1",
      code: "FROZEN",
      name: "Frozen",
      description: undefined,
    });
    expect(init.params.header["Idempotency-Key"]).toMatch(/^[0-9a-f-]{36}$/);
  });

  it("a taken code lands under Code", async () => {
    POST.mockResolvedValue(reply(409, { code: "CATALOG.CATEGORY_CODE_TAKEN" }));
    wrap(<CategoryForm organizationId="o1" onDone={vi.fn()} />);
    fireEvent.change(screen.getByLabelText(/^Code/), { target: { value: "DAIRY" } });
    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: "Dairy" } });
    fireEvent.click(screen.getByRole("button", { name: "Create category" }));
    expect(
      await screen.findByText("Another category in this organization already uses this code."),
    ).toBeTruthy();
  });

  it("an edit sends If-Match and a stale version keeps the text with a way out", async () => {
    PUT.mockResolvedValue(reply(412, { code: "COMMON.VERSION_CONFLICT" }));
    wrap(
      <CategoryForm
        organizationId="o1"
        category={{ id: "c1", code: "DAIRY", name: "Dairy", description: null, status: "ACTIVE", version: 7 }}
        onDone={vi.fn()}
      />,
    );
    fireEvent.change(screen.getByLabelText(/^Name/), { target: { value: "Dairy & eggs" } });
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    expect(await screen.findByRole("button", { name: "Close and show the latest" })).toBeTruthy();
    expect(screen.getByLabelText(/^Name/)).toHaveValue("Dairy & eggs");
    expect(PUT.mock.calls[0]![1].params.header["If-Match"]).toBe('"7"');
  });
});
