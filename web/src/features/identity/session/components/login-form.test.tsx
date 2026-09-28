import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { LoginForm } from "./login-form.client";

const signIn = vi.fn();
vi.mock("@/data/api/auth", () => ({ signIn: (...a: unknown[]) => signIn(...a) }));
vi.mock("next/navigation", () => ({
  useSearchParams: () => new URLSearchParams("next=/demo/catalog/products"),
}));

const assign = vi.fn();
beforeEach(() => {
  vi.stubGlobal("location", { ...window.location, assign });
});

async function submit(username = "admin", password = "secret") {
  fireEvent.change(screen.getByLabelText("Username"), { target: { value: username } });
  fireEvent.change(screen.getByLabelText("Password"), { target: { value: password } });
  fireEvent.click(screen.getByRole("button", { name: "Sign in" }));
}

describe("LoginForm", () => {
  afterEach(() => {
    cleanup();
    signIn.mockReset();
    assign.mockReset();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it("goes to the requested page with a full load after signing in", async () => {
    signIn.mockResolvedValue({ ok: true });
    render(<LoginForm />);
    await submit();
    await waitFor(() => expect(assign).toHaveBeenCalledWith("/demo/catalog/products"));
  });

  it("wrong credentials: message under Password, password cleared and focused, username kept", async () => {
    signIn.mockResolvedValue({
      ok: false,
      error: new ApiError(401, { code: "IDENTITY.INVALID_CREDENTIALS" }),
    });
    render(<LoginForm />);
    await submit("rahim", "wrong");
    expect(await screen.findByText("The username or password is incorrect.")).toBeTruthy();
    expect(screen.getByLabelText("Password")).toHaveValue("");
    expect(screen.getByLabelText("Password")).toHaveFocus();
    expect(screen.getByLabelText("Username")).toHaveValue("rahim");
  });

  it("rate limited: counts the backend's Retry-After down and blocks the button until then", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    signIn.mockResolvedValue({
      ok: false,
      error: new ApiError(429, { code: "COMMON.RATE_LIMITED" }, { retryAfter: 3 }),
    });
    render(<LoginForm />);
    await submit();
    expect(await screen.findByText(/wait 3 seconds/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Sign in" })).toBeDisabled();
    await act(() => vi.advanceTimersByTimeAsync(3100));
    expect(screen.queryByText(/Too many attempts/)).toBeNull();
    expect(screen.getByRole("button", { name: "Sign in" })).toBeEnabled();
  });

  it("anything unexpected shows what happened and the reference to quote", async () => {
    signIn.mockResolvedValue({
      ok: false,
      error: new ApiError(500, { code: "COMMON.UNEXPECTED", correlationId: "c-77" }),
    });
    render(<LoginForm />);
    await submit();
    expect(await screen.findByText("Something went wrong on our side.")).toBeTruthy();
    expect(screen.getByText("c-77")).toBeTruthy();
  });

  it("the server being down says so", async () => {
    signIn.mockResolvedValue({ ok: false, error: ApiError.network(new TypeError("fetch failed")) });
    render(<LoginForm />);
    await submit();
    expect(await screen.findByText("Can't reach the server.")).toBeTruthy();
  });

  it("asks for both fields before sending anything", async () => {
    render(<LoginForm />);
    fireEvent.change(screen.getByLabelText("Username"), { target: { value: "   " } });
    fireEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect(await screen.findByText("Enter your username.")).toBeTruthy();
    expect(screen.getByText("Enter your password.")).toBeTruthy();
    expect(signIn).not.toHaveBeenCalled();
  });
});
