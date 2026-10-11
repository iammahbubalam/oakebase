import { describe, expect, it } from "vitest";
import { clientContext, clientHeaders } from "./client-address";

describe("client address forwarding", () => {
  it("passes the caller's address and browser on to Spring", () => {
    const context = clientContext(new Headers({ "x-forwarded-for": "203.0.113.9", "user-agent": "Firefox" }));
    expect(clientHeaders(context)).toEqual({ "X-Forwarded-For": "203.0.113.9", "User-Agent": "Firefox" });
  });

  it("adds nothing it does not know", () => {
    expect(clientHeaders(clientContext(new Headers()))).toEqual({});
    expect(clientHeaders(undefined)).toEqual({});
  });

  it("with no proxy in front (TRUST_PROXY=0) a browser's own X-Forwarded-For is not passed on", () => {
    const context = clientContext(
      new Headers({ "x-forwarded-for": "6.6.6.6", "user-agent": "Firefox" }),
      false,
    );
    expect(clientHeaders(context)).toEqual({ "User-Agent": "Firefox" });
  });
});
