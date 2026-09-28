import { describe, expect, it, vi } from "vitest";
import { ApiError } from "./errors";
import { attempt } from "./attempt";

vi.mock("next/navigation", () => ({
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  redirect: (to: string) => {
    throw new Error(`NEXT_REDIRECT ${to}`);
  },
}));

describe("attempt", () => {
  it("returns the data", async () => {
    expect(await attempt(async () => [1, 2])).toEqual({ ok: true, data: [1, 2] });
  });

  it("turns a network failure into a plain, serializable error for the page", async () => {
    const result = await attempt(async () => {
      throw ApiError.network(new TypeError("fetch failed"), "c-1");
    });
    expect(result).toEqual({
      ok: false,
      error: expect.objectContaining({ category: "network", code: "WEB.UNREACHABLE", correlationId: "c-1" }),
    });
    expect(JSON.parse(JSON.stringify(result))).toEqual(result);
  });

  it("sends a 404 to the not-found page", async () => {
    await expect(
      attempt(async () => Promise.reject(new ApiError(404, { code: "CATALOG.PRODUCT_NOT_FOUND" }))),
    ).rejects.toThrow("NEXT_NOT_FOUND");
  });

  it("sends a lost session to /login", async () => {
    await expect(attempt(async () => Promise.reject(new ApiError(401, null)))).rejects.toThrow(
      "NEXT_REDIRECT /login",
    );
  });

  it("lets a bug through to the error boundary", async () => {
    const bug = new TypeError("x is undefined");
    await expect(attempt(async () => Promise.reject(bug))).rejects.toBe(bug);
  });
});
