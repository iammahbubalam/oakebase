import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { getSession, requireSession } from "./get-session";

const GET = vi.fn();
vi.mock("@/data/api/server", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { serverApi: { GET: (...args: unknown[]) => GET(...args) }, unwrap: dataOrThrow };
});
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`redirect:${url}`);
  },
}));

const me = {
  id: "u1",
  type: "STAFF",
  displayName: "Rahim",
  superAdmin: false,
  organization: { id: "o1", code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants: [{ permission: "SALES.SELL", scopeType: "LOCATION", scopeId: "l1" }],
  permissions: ["SALES.SELL"],
};
const ok = (data: unknown) => ({ data, response: new Response(null, { status: 200 }) });
const fail = (status: number, code: string) => ({
  error: { code },
  response: new Response(null, { status }),
});

describe("getSession", () => {
  // One module instance for the whole file: React's cache() only memoizes inside a server render,
  // so every call here reaches the (mocked) client.
  afterEach(() => GET.mockReset());

  it("maps /me to the minimal session — without the scope-blind permission list", async () => {
    GET.mockResolvedValue(ok(me));
    const session = await getSession();
    expect(session).toEqual({
      userId: "u1",
      displayName: "Rahim",
      superAdmin: false,
      organization: { id: "o1", code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
      grants: [{ permission: "SALES.SELL", scopeType: "LOCATION", scopeId: "l1" }],
      structure: null,
    });
    expect(session).not.toHaveProperty("permissions");
  });

  it("is null when the backend says the session is gone", async () => {
    GET.mockResolvedValue(fail(401, "COMMON.UNAUTHENTICATED"));
    expect(await getSession()).toBeNull();
  });

  it("does not hide other failures behind a sign-out", async () => {
    GET.mockResolvedValue(fail(500, "COMMON.UNEXPECTED"));
    await expect(getSession()).rejects.toBeInstanceOf(ApiError);
  });

  it("requireSession redirects to /login without a session", async () => {
    GET.mockResolvedValue(fail(401, "COMMON.UNAUTHENTICATED"));
    await expect(requireSession()).rejects.toThrow("redirect:/login");
  });
});
