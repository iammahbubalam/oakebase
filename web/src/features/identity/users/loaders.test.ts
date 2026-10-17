import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";

vi.mock("server-only", () => ({}));
const GET = vi.fn();
vi.mock("@/data/api/server", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { serverApi: { GET: (...a: unknown[]) => GET(...a) }, unwrap: dataOrThrow };
});

import { loadUserName } from "./loaders";

const answer = (status: number, body: object) =>
  status < 300
    ? { data: body, response: new Response(null, { status }) }
    : { error: body, response: new Response(null, { status }) };

beforeEach(() => GET.mockReset());

describe("loadUserName — a label, never a reason to fail a page", () => {
  it("the person's display name", async () => {
    GET.mockResolvedValue(
      answer(200, { id: "u1", username: "jdoe", displayName: "Jane Doe", status: "ACTIVE", version: 1 }),
    );
    await expect(loadUserName("org-1", "u1")).resolves.toBe("Jane Doe");
  });

  it("not found, or not readable by this person: null, not an error", async () => {
    GET.mockResolvedValue(answer(404, { code: "IDENTITY.USER_NOT_FOUND", message: "x", correlationId: "c" }));
    await expect(loadUserName("org-1", "gone")).resolves.toBeNull();
    GET.mockResolvedValue(answer(403, { code: "COMMON.FORBIDDEN", message: "x", correlationId: "c" }));
    await expect(loadUserName("org-1", "u1")).resolves.toBeNull();
  });

  it("a real failure is still a failure", async () => {
    GET.mockResolvedValue(answer(500, { code: "COMMON.UNEXPECTED", message: "x", correlationId: "c" }));
    await expect(loadUserName("org-1", "u1")).rejects.toBeInstanceOf(ApiError);
  });
});
