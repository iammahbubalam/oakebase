import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";
import { EmptyState } from "./empty-state";
import { ErrorState } from "./error-state.client";
import { NoPermission } from "./no-permission";

const refresh = vi.fn();
const back = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh, back }) }));

describe("ErrorState", () => {
  afterEach(() => {
    cleanup();
    refresh.mockReset();
  });

  it("network: says it cannot reach the server, and Try again re-renders the page", () => {
    render(<ErrorState error={ApiError.network(new TypeError("fetch failed")).toSnapshot()} />);
    expect(screen.getByRole("alert")).toBeTruthy();
    expect(screen.getByRole("heading", { name: "Can't reach the server." })).toHaveFocus();
    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("server: shows the correlation id to quote", () => {
    render(
      <ErrorState
        error={new ApiError(500, { code: "COMMON.UNEXPECTED", correlationId: "c-42" }).toSnapshot()}
      />,
    );
    expect(screen.getByText("c-42")).toBeTruthy();
  });

  it("an unexpected error from a boundary: generic words, the digest as reference, the boundary's retry", () => {
    const retry = vi.fn();
    render(<ErrorState error={new Error("hidden in production")} reference="d-123" onRetry={retry} />);
    expect(screen.getByRole("heading", { name: "Something went wrong." })).toBeTruthy();
    expect(screen.getByText("d-123")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Try again" }));
    expect(retry).toHaveBeenCalledTimes(1);
    expect(refresh).not.toHaveBeenCalled();
  });

  it("session gone: offers sign-in", () => {
    render(<ErrorState error={new ApiError(401, null).toSnapshot()} />);
    expect(screen.getByRole("link", { name: "Sign in" })).toHaveAttribute("href", "/login");
  });
});

describe("EmptyState and NoPermission", () => {
  afterEach(cleanup);

  it("empty state shows its title and action", () => {
    render(<EmptyState title="No products yet">Create the first one.</EmptyState>);
    expect(screen.getByText("No products yet")).toBeTruthy();
    expect(screen.getByText("Create the first one.")).toBeTruthy();
  });

  it("no permission never names a record", () => {
    render(<NoPermission what="purchasing" />);
    expect(screen.getByText("You don't have access to purchasing.")).toBeTruthy();
  });
});
