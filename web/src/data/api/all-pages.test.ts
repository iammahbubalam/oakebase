import { describe, expect, it, vi } from "vitest";
import { ApiError } from "./errors";
import { allPages } from "./all-pages";

const page = (items: number[], nextCursor: string | null) => ({
  data: { items, nextCursor },
  response: new Response(null, { status: 200 }),
});

describe("allPages — pickers must offer every option, not the first page", () => {
  it("follows the cursor to the end and keeps the order", async () => {
    const get = vi
      .fn()
      .mockResolvedValueOnce(page([1, 2], "c1"))
      .mockResolvedValueOnce(page([3, 4], "c2"))
      .mockResolvedValueOnce(page([5], null));
    expect(await allPages(get)).toEqual([1, 2, 3, 4, 5]);
    expect(get.mock.calls.map(([cursor]) => cursor)).toEqual([undefined, "c1", "c2"]);
  });

  it("one page is one call", async () => {
    const get = vi.fn().mockResolvedValue(page([1], null));
    expect(await allPages(get)).toEqual([1]);
    expect(get).toHaveBeenCalledTimes(1);
  });

  it("a list that never ends fails loudly instead of silently cutting the picker off", async () => {
    const get = vi.fn().mockResolvedValue(page([1], "more"));
    const failure = await allPages(get, 3).catch((e: unknown) => e);
    // An ApiError, so `attempt()` shows it as a message ("narrow the list") instead of crashing the page.
    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({ code: "WEB.LIST_TOO_LONG", status: 422 });
    expect(get).toHaveBeenCalledTimes(3);
  });

  it("a backend failure on any page is thrown as the ApiError, not swallowed", async () => {
    const get = vi
      .fn()
      .mockResolvedValueOnce(page([1], "c1"))
      .mockResolvedValueOnce({
        error: { code: "COMMON.FORBIDDEN" },
        response: new Response(null, { status: 403 }),
      });
    await expect(allPages(get)).rejects.toBeInstanceOf(ApiError);
  });
});
