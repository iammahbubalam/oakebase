import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { searchSuppliers } from "./search";

const GET = vi.fn();
vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { api: { GET: (...a: unknown[]) => GET(...a) }, unwrap: dataOrThrow };
});

const view = (id: string, name: string, status = "ACTIVE") => ({ id, code: `S-${id}`, name, status });
const ok = (body: object) => ({ data: body, response: new Response(null, { status: 200 }) });
const signal = new AbortController().signal;

beforeEach(() => GET.mockReset());

describe("searchSuppliers", () => {
  it("asks the backend's ?q= for a few rows and offers 'Name (CODE)', the code selecting it", async () => {
    GET.mockResolvedValue(ok({ items: [view("1", "Sylhet Tea")], nextCursor: null }));
    const options = await searchSuppliers("org-1", { activeOnly: true })("syl", signal);
    expect(GET).toHaveBeenCalledTimes(1);
    expect(GET.mock.calls[0]?.[0]).toBe("/api/v1/suppliers");
    expect(GET.mock.calls[0]?.[1].params.query).toEqual({ organizationId: "org-1", q: "syl", limit: 20 });
    expect(GET.mock.calls[0]?.[1].signal).toBe(signal);
    expect(options).toEqual([{ id: "1", label: "Sylhet Tea (S-1)", keys: ["S-1"] }]);
  });

  it("empty text sends no q at all", async () => {
    GET.mockResolvedValue(ok({ items: [], nextCursor: null }));
    await searchSuppliers("org-1", { activeOnly: true })("", signal);
    expect(GET.mock.calls[0]?.[1].params.query.q).toBeUndefined();
  });

  it("a form offers only active suppliers; a filter offers archived ones too", async () => {
    GET.mockResolvedValue(
      ok({ items: [view("1", "Sylhet Tea"), view("2", "Old farm", "ARCHIVED")], nextCursor: null }),
    );
    expect((await searchSuppliers("o", { activeOnly: true })("a", signal)).map((o) => o.id)).toEqual(["1"]);
    expect((await searchSuppliers("o", { activeOnly: false })("a", signal)).map((o) => o.id)).toEqual([
      "1",
      "2",
    ]);
  });

  it("a real failure of the search reaches the picker", async () => {
    GET.mockResolvedValue({
      error: { code: "COMMON.INTERNAL", message: "x", correlationId: "c" },
      response: new Response(null, { status: 500 }),
    });
    await expect(searchSuppliers("o", { activeOnly: true })("a", signal)).rejects.toBeInstanceOf(ApiError);
  });
});
