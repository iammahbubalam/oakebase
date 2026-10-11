import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { MySessionRow } from "../mappers";
import { SessionsPage } from "./sessions-page";

const refresh = vi.fn();
const push = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, push, back: vi.fn() }) }));
const success = vi.fn();
vi.mock("sonner", () => ({
  toast: { success: (m: string) => success(m), error: vi.fn(), info: vi.fn() },
}));

const DELETE = vi.fn();

vi.mock("@/data/api/browser", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return {
    api: {
      GET: vi.fn(),
      POST: vi.fn(),
      PUT: vi.fn(),
      DELETE: (...a: unknown[]) => DELETE(...a),
    },
    unwrap: dataOrThrow,
  };
});

const reply = (status: number, body: object) =>
  status < 300
    ? { data: body, response: new Response(null, { status }) }
    : { error: body, response: new Response(null, { status }) };

const wrap = (ui: React.ReactNode) =>
  render(<QueryClientProvider client={testQueryClient()}>{ui}</QueryClientProvider>);

const sampleSession: MySessionRow = {
  id: "ses-1",
  device: "Chrome on MacOS",
  deviceLabel: "Chrome on MacOS",
  lastSeenFrom: "192.168.1.50",
  signedInAt: "2026-10-05T08:00:00Z",
  lastUsedAt: "2026-10-05T09:00:00Z",
  expiresAt: "2026-10-12T08:00:00Z",
  current: false,
};

describe("SessionsPage", () => {
  afterEach(() => {
    cleanup();
    DELETE.mockReset();
    success.mockReset();
  });

  it("renders empty state when no sessions exist", () => {
    wrap(<SessionsPage sessions={[]} timeZone="UTC" />);
    expect(screen.getByText("No active sessions found.")).toBeTruthy();
  });

  it("renders session list with device and IP address", () => {
    wrap(<SessionsPage sessions={[sampleSession]} timeZone="UTC" />);
    expect(screen.getByText("Chrome on MacOS")).toBeTruthy();
    expect(screen.getByText("(192.168.1.50)")).toBeTruthy();
    expect(screen.getByRole("button", { name: "End session" })).toBeTruthy();
  });

  it("prompts confirmation and deletes session when clicked", async () => {
    DELETE.mockResolvedValue(reply(204, {}));
    wrap(<SessionsPage sessions={[sampleSession]} timeZone="UTC" />);

    fireEvent.click(screen.getByRole("button", { name: "End session" }));
    expect(await screen.findByText("End this session?")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "End session" }));
    await waitFor(() => expect(DELETE).toHaveBeenCalled());
    const [path, init] = DELETE.mock.calls[0]!;
    expect(path).toBe("/api/v1/me/sessions/{id}");
    expect(init.params.path).toEqual({ id: "ses-1" });
    expect(success).toHaveBeenCalledWith("Session ended");
  });

  it("marks the session in use as 'This device', lists it first, and warns before ending it", async () => {
    DELETE.mockResolvedValue(reply(204, {}));
    wrap(
      <SessionsPage
        sessions={[
          { ...sampleSession, id: "other", deviceLabel: "Firefox on Linux" },
          { ...sampleSession, id: "mine", deviceLabel: "Chrome on MacOS", current: true },
        ]}
        timeZone="Asia/Dhaka"
      />,
    );
    expect(screen.getByText("This device")).toBeTruthy();
    const items = screen.getAllByRole("listitem");
    expect(items[0]!.textContent).toContain("Chrome on MacOS"); // the session in use is first
    fireEvent.click(screen.getAllByRole("button", { name: /End session/ })[0]!);
    expect(await screen.findByText(/This is the session you are using right now/)).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "End session" }));
    await waitFor(() => expect(DELETE).toHaveBeenCalled());
    await waitFor(() => expect(push).toHaveBeenCalledWith("/login")); // signed out here too
  });
});
