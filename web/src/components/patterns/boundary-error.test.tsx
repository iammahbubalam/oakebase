import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { BoundaryError, reportClientError } from "./boundary-error.client";

vi.mock("next/navigation", () => ({
  usePathname: () => "/acme/sales",
  useRouter: () => ({ refresh: vi.fn() }),
}));

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("reporting an unexpected error", () => {
  it("sends the allow-listed report to our own server, once, with the page path", async () => {
    const beacon = vi.fn().mockReturnValue(true);
    vi.stubGlobal("navigator", { sendBeacon: beacon });
    const error = Object.assign(new Error("secret message"), { digest: "9988" });
    render(<BoundaryError error={error} onRetry={() => undefined} />);
    expect(beacon).toHaveBeenCalledTimes(1);
    expect(beacon.mock.calls[0]![0]).toBe("/api/client-errors");
    const body = JSON.parse(await (beacon.mock.calls[0]![1] as Blob).text());
    expect(body).toEqual({ route: "/acme/sales", name: "Error", digest: "9988" });
    expect(JSON.stringify(body)).not.toMatch(/secret/);
    vi.unstubAllGlobals();
  });

  it("still shows the error state, with the digest as the reference", () => {
    vi.stubGlobal("navigator", { sendBeacon: vi.fn().mockReturnValue(true) });
    render(
      <BoundaryError error={Object.assign(new Error("x"), { digest: "abc123" })} onRetry={() => undefined} />,
    );
    expect(screen.getByRole("alert")).toBeTruthy();
    expect(screen.getByText(/abc123/)).toBeTruthy();
    vi.unstubAllGlobals();
  });

  it("a failing or missing beacon never throws", () => {
    vi.stubGlobal("navigator", {});
    expect(() => reportClientError(new Error("x"), "/a")).not.toThrow();
    vi.stubGlobal("navigator", {
      sendBeacon: () => {
        throw new Error("blocked");
      },
    });
    expect(() => reportClientError(new Error("x"), "/a")).not.toThrow();
    vi.unstubAllGlobals();
  });
});
