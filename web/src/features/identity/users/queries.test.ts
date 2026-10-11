import { describe, expect, it, vi } from "vitest";
import { USER_FILTERS } from "./schemas";

const GET = vi.fn();
vi.mock("@/data/api/browser", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/data/api/browser")>()),
  api: { GET: (...args: unknown[]) => GET(...args) },
}));

import { fetchUsersPage } from "./queries";

describe("the users list search", () => {
  it("sends the search text as q, with the organization and the cursor", async () => {
    GET.mockResolvedValue({ data: { items: [], nextCursor: null }, response: { status: 200, ok: true } });
    await fetchUsersPage("o1", { q: "nadia" })("cur", 25);
    const [path, init] = GET.mock.calls[0]!;
    expect(path).toBe("/api/v1/users");
    expect(init.params.query).toEqual({ organizationId: "o1", q: "nadia", cursor: "cur", limit: 25 });
  });

  it("sends no q when nothing is searched", async () => {
    GET.mockClear();
    GET.mockResolvedValue({ data: { items: [], nextCursor: null }, response: { status: 200, ok: true } });
    await fetchUsersPage("o1", {})(undefined, 25);
    expect(GET.mock.calls[0]![1].params.query.q).toBeUndefined();
  });

  it("the URL filter trims, and drops an empty or over-long search", () => {
    expect(USER_FILTERS.q.safeParse("  nadia ").data).toBe("nadia");
    expect(USER_FILTERS.q.safeParse("").success).toBe(false);
    expect(USER_FILTERS.q.safeParse("x".repeat(101)).success).toBe(false);
  });
});
