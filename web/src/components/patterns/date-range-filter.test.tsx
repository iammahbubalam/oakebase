import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DateRangeFilter } from "./date-range-filter.client";

const replace = vi.fn();
let search = "";
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/acme/inventory/movements",
  useSearchParams: () => new URLSearchParams(search),
}));

afterEach(() => {
  cleanup();
  replace.mockReset();
  search = "";
});

describe("DateRangeFilter", () => {
  it("both inputs are reachable by their label (a screen reader says what they are)", () => {
    render(<DateRangeFilter />);
    expect(screen.getByLabelText("From date")).toBeTruthy();
    expect(screen.getByLabelText("To date")).toBeTruthy();
  });

  it("picking a date puts the plain date in the URL — not an instant, which the page converts", () => {
    render(<DateRangeFilter />);
    fireEvent.change(screen.getByLabelText("From date"), { target: { value: "2026-10-01" } });
    expect(replace).toHaveBeenCalledWith("/acme/inventory/movements?from=2026-10-01", { scroll: false });
  });

  it("keeps the other parameters of the URL", () => {
    search = "warehouseId=w1&reasonCode=SALE";
    render(<DateRangeFilter to="2026-10-31" />);
    fireEvent.change(screen.getByLabelText("From date"), { target: { value: "2026-10-01" } });
    const url = String(replace.mock.calls[0]?.[0]);
    expect(url).toContain("warehouseId=w1");
    expect(url).toContain("reasonCode=SALE");
    expect(url).toContain("from=2026-10-01");
  });

  it("emptying a date removes it from the URL", () => {
    search = "from=2026-10-01";
    render(<DateRangeFilter from="2026-10-01" />);
    fireEvent.change(screen.getByLabelText("From date"), { target: { value: "" } });
    expect(replace).toHaveBeenCalledWith("/acme/inventory/movements", { scroll: false });
  });

  it("the two dates limit each other, so a range that ends before it starts cannot be picked", () => {
    render(<DateRangeFilter from="2026-10-05" to="2026-10-20" />);
    expect(screen.getByLabelText("From date").getAttribute("max")).toBe("2026-10-20");
    expect(screen.getByLabelText("To date").getAttribute("min")).toBe("2026-10-05");
  });

  it("Clear dates removes both, and only shows when a date is set", () => {
    const { rerender } = render(<DateRangeFilter />);
    expect(screen.queryByRole("button", { name: "Clear dates" })).toBeNull();
    search = "from=2026-10-01&to=2026-10-31&reasonCode=SALE";
    rerender(<DateRangeFilter from="2026-10-01" to="2026-10-31" />);
    fireEvent.click(screen.getByRole("button", { name: "Clear dates" }));
    expect(replace).toHaveBeenCalledWith("/acme/inventory/movements?reasonCode=SALE", { scroll: false });
  });

  it("shows what was just picked at once, and the URL's value again when the page catches up", () => {
    const { rerender } = render(<DateRangeFilter />);
    const input = screen.getByLabelText("From date") as HTMLInputElement;
    fireEvent.change(input, { target: { value: "2026-10-01" } });
    expect(input.value).toBe("2026-10-01");
    rerender(<DateRangeFilter from="2026-10-01" />);
    expect((screen.getByLabelText("From date") as HTMLInputElement).value).toBe("2026-10-01");
  });
});
