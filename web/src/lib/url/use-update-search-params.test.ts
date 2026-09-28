import { renderHook } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { useUpdateSearchParams } from "./use-update-search-params";

const replace = vi.fn();
const push = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, push }),
  usePathname: () => "/demo/customers",
  useSearchParams: () => new URLSearchParams("stage=LEAD&q=rahim"),
}));

describe("useUpdateSearchParams", () => {
  it("changes one parameter, keeps the others, and replaces the history entry", () => {
    const { result } = renderHook(() => useUpdateSearchParams());
    result.current({ stage: "CUSTOMER" });
    expect(replace).toHaveBeenCalledWith("/demo/customers?q=rahim&stage=CUSTOMER", { scroll: false });
    expect(push).not.toHaveBeenCalled();
  });

  it("removes a parameter set to empty", () => {
    const { result } = renderHook(() => useUpdateSearchParams());
    result.current({ q: "" });
    expect(replace).toHaveBeenLastCalledWith("/demo/customers?stage=LEAD", { scroll: false });
  });
});
