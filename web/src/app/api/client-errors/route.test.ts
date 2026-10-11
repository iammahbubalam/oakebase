import { NextRequest } from "next/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { POST } from "./route";

const post = (
  body: string,
  headers: Record<string, string> = { origin: "http://localhost:3000", host: "localhost:3000" },
) => new NextRequest("http://localhost:3000/api/client-errors", { method: "POST", body, headers });

describe("POST /api/client-errors", () => {
  const log = vi.spyOn(console, "error");
  beforeEach(() => log.mockImplementation(() => undefined));
  afterEach(() => log.mockReset());

  it("writes one structured line with the allow-listed fields and the app version", async () => {
    const res = await POST(
      post(
        JSON.stringify({
          route: "/acme/sales/orders/abc?x=1",
          name: "ApiError",
          category: "server",
          code: "COMMON.UNEXPECTED",
          correlationId: "c-1",
        }),
      ),
    );
    expect(res.status).toBe(204);
    expect(log).toHaveBeenCalledTimes(1);
    const line = JSON.parse(String(log.mock.calls[0]![0]));
    expect(line).toMatchObject({
      event: "client_error",
      route: "/acme/sales/orders/abc",
      name: "ApiError",
      category: "server",
      code: "COMMON.UNEXPECTED",
      correlationId: "c-1",
    });
    expect(line.appVersion).toMatch(/^\d+\.\d+\.\d+/);
  });

  it("logs nothing a hand-made request adds: message, stack, token", async () => {
    await POST(
      post(
        JSON.stringify({ route: "/a", name: "Error", message: "Rahim 01711", stack: "at x", token: "eyJ" }),
      ),
    );
    const text = String(log.mock.calls[0]![0]);
    expect(text).not.toMatch(/Rahim|01711|at x|eyJ/);
  });

  it("refuses a request from another origin, and one with no Origin at all", async () => {
    expect((await POST(post("{}", { origin: "https://evil.example", host: "localhost:3000" }))).status).toBe(
      403,
    );
    expect((await POST(post("{}", { host: "localhost:3000" }))).status).toBe(403);
    expect(log).not.toHaveBeenCalled();
  });

  it("refuses a body that is too big, not JSON, or not a report", async () => {
    expect((await POST(post("x".repeat(3000)))).status).toBe(413);
    expect((await POST(post("not json"))).status).toBe(400);
    expect((await POST(post(JSON.stringify({ name: "no route" })))).status).toBe(400);
    expect(log).not.toHaveBeenCalled();
  });
});
