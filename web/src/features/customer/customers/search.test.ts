import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { searchCustomers } from "./search";

const GET = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { GET: (...a: unknown[]) => GET(...a) }, unwrap: dataOrThrow };
});

const view = (id: string, name: string, status = "ACTIVE") => ({
  id,
  code: `C-${id}`,
  name,
  status,
});
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });
const missing = () => ({
  error: { code: "CUSTOMER.NOT_FOUND", message: "none", correlationId: "c" },
  response: new Response(null, { status: 404 }),
});
const signal = new AbortController().signal;

beforeEach(() => GET.mockReset());

describe("searchCustomers", () => {
  it("asks the backend's ?q= for a few rows and offers 'Name (CODE)', the code selecting it", async () => {
    GET.mockResolvedValue(ok({ items: [view("1", "Alice")], nextCursor: null }));
    const options = await searchCustomers("org-1", { activeOnly: true })("ali", signal);
    expect(GET).toHaveBeenCalledTimes(1);
    expect(GET.mock.calls[0]?.[0]).toBe("/api/v1/customers");
    expect(GET.mock.calls[0]?.[1].params.query).toEqual({ organizationId: "org-1", q: "ali", limit: 20 });
    expect(GET.mock.calls[0]?.[1].signal).toBe(signal);
    expect(options).toEqual([{ id: "1", label: "Alice (C-1)", keys: ["C-1"] }]);
  });

  it("empty text sends no q at all", async () => {
    GET.mockResolvedValue(ok({ items: [], nextCursor: null }));
    await searchCustomers("org-1", { activeOnly: true })("", signal);
    expect(GET.mock.calls[0]?.[1].params.query.q).toBeUndefined();
  });

  it("a form offers only active customers; a filter offers archived ones too", async () => {
    const page = ok({ items: [view("1", "Alice"), view("2", "Old shop", "ARCHIVED")], nextCursor: null });
    GET.mockResolvedValue(page);
    expect((await searchCustomers("o", { activeOnly: true })("a", signal)).map((o) => o.id)).toEqual(["1"]);
    expect((await searchCustomers("o", { activeOnly: false })("a", signal)).map((o) => o.id)).toEqual([
      "1",
      "2",
    ]);
  });

  it("a phone number, however written, also asks the exact phone lookup and puts that customer first", async () => {
    GET.mockImplementation(async (path: string) =>
      path === "/api/v1/customers/lookup"
        ? ok(view("9", "Zenith"))
        : ok({ items: [view("1", "Alice"), view("9", "Zenith")], nextCursor: null }),
    );
    const options = await searchCustomers("org-1", { activeOnly: true })("01711-222 333", signal);
    const lookup = GET.mock.calls.find((c) => c[0] === "/api/v1/customers/lookup");
    expect(lookup?.[1].params.query).toEqual({ organizationId: "org-1", phone: "01711222333" });
    expect(options.map((o) => o.id)).toEqual(["9", "1"]); // once, first
    expect(options[0]?.keys).toContain("01711-222 333"); // the number as typed selects it
  });

  it("no customer with that number is not a failure", async () => {
    GET.mockImplementation(async (path: string) =>
      path === "/api/v1/customers/lookup" ? missing() : ok({ items: [view("1", "Alice")], nextCursor: null }),
    );
    const options = await searchCustomers("o", { activeOnly: true })("01711222333", signal);
    expect(options.map((o) => o.id)).toEqual(["1"]);
  });

  it("text that is not a phone number never calls the lookup", async () => {
    GET.mockResolvedValue(ok({ items: [], nextCursor: null }));
    await searchCustomers("o", { activeOnly: true })("alice 12", signal);
    expect(GET.mock.calls.map((c) => c[0])).toEqual(["/api/v1/customers"]);
  });

  it("a real failure of the search reaches the picker", async () => {
    GET.mockResolvedValue({
      error: { code: "COMMON.INTERNAL", message: "x", correlationId: "c" },
      response: new Response(null, { status: 500 }),
    });
    await expect(searchCustomers("o", { activeOnly: true })("a", signal)).rejects.toBeInstanceOf(ApiError);
  });
});
