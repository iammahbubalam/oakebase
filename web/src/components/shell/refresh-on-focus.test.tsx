import { cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { HIDDEN_FOR_MS, RefreshOnFocus } from "./refresh-on-focus.client";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));

function setVisibility(state: "hidden" | "visible") {
  Object.defineProperty(document, "visibilityState", { configurable: true, value: state });
  document.dispatchEvent(new Event("visibilitychange"));
}

describe("RefreshOnFocus", () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    cleanup();
    refresh.mockReset();
    vi.useRealTimers();
    setVisibility("visible");
    refresh.mockReset();
  });

  it("redraws the page when the tab returns after the minimum time away", () => {
    render(<RefreshOnFocus />);
    setVisibility("hidden");
    vi.advanceTimersByTime(HIDDEN_FOR_MS);
    setVisibility("visible");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("does not redraw after a short switch to another tab", () => {
    render(<RefreshOnFocus />);
    setVisibility("hidden");
    vi.advanceTimersByTime(HIDDEN_FOR_MS - 1);
    setVisibility("visible");
    expect(refresh).not.toHaveBeenCalled();
  });

  it("does nothing when the tab was never hidden, and stops listening when it unmounts", () => {
    const view = render(<RefreshOnFocus />);
    setVisibility("visible");
    expect(refresh).not.toHaveBeenCalled();
    view.unmount();
    setVisibility("hidden");
    vi.advanceTimersByTime(HIDDEN_FOR_MS);
    setVisibility("visible");
    expect(refresh).not.toHaveBeenCalled();
  });
});
