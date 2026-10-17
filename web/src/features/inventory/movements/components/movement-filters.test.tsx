import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { MovementFiltersForm } from "./movement-filters.client";

const replace = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/acme/inventory/movements",
  useSearchParams: () => new URLSearchParams("locationId=w1"),
}));

const locations = [{ id: "w1", code: "WH-1", name: "Main", label: "Main (WH-1)", typeCode: "STORE" }];
function renderForm(props: Partial<React.ComponentProps<typeof MovementFiltersForm>> = {}) {
  return render(
    <MovementFiltersForm
      locations={locations}
      currentLocationId="w1"
      urlFilters={{}}
      productFilter={
        <label>
          Product
          <input aria-label="Product" />
        </label>
      }
      {...props}
    />,
  );
}

afterEach(() => {
  cleanup();
  replace.mockReset();
});

describe("MovementFiltersForm", () => {
  it("every filter has a label a screen reader can reach", () => {
    renderForm();
    for (const label of ["Place", "Product", "Reason", "From date", "To date"]) {
      expect(screen.getByLabelText(label), label).toBeTruthy();
    }
  });

  it("shows the product filter the page built, and nothing when the page built none (a user who may not read products)", () => {
    renderForm();
    expect(screen.getByLabelText("Product")).toBeTruthy();
    cleanup();
    renderForm({ productFilter: undefined });
    expect(screen.queryByLabelText("Product")).toBeNull();
  });

  it("shows the reason from the URL and changes it", () => {
    renderForm({ urlFilters: { reasonCode: "DAMAGE" } });
    expect((screen.getByLabelText("Reason") as HTMLSelectElement).value).toBe("DAMAGE");
    fireEvent.change(screen.getByLabelText("Reason"), { target: { value: "" } });
    expect(replace).toHaveBeenCalledWith("/acme/inventory/movements?locationId=w1", { scroll: false });
  });
});
