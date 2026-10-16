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
const products = [
  { id: "p1", label: "MILK-1L — Fresh milk", keys: ["MILK-1L"] },
  { id: "p2", label: "GHEE-500 — Ghee", keys: ["GHEE-500"] },
];

function renderForm(props: Partial<React.ComponentProps<typeof MovementFiltersForm>> = {}) {
  return render(
    <MovementFiltersForm
      locations={locations}
      currentLocationId="w1"
      urlFilters={{}}
      productOptions={products}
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

  it("choosing a product by its code puts the product's id in the URL — not what was typed", () => {
    renderForm();
    fireEvent.change(screen.getByLabelText("Product"), { target: { value: "ghee-500" } });
    expect(replace).toHaveBeenCalledWith("/acme/inventory/movements?locationId=w1&productId=p2", {
      scroll: false,
    });
  });

  it("typing text that is not a product does not touch the URL while no product is chosen", () => {
    renderForm();
    fireEvent.change(screen.getByLabelText("Product"), { target: { value: "zzz" } });
    expect(replace).not.toHaveBeenCalled();
  });

  it("editing the box after a product was chosen clears the product filter", () => {
    renderForm({ urlFilters: { productId: "p1" } });
    expect((screen.getByLabelText("Product") as HTMLInputElement).value).toBe("MILK-1L — Fresh milk");
    fireEvent.change(screen.getByLabelText("Product"), { target: { value: "zzz" } });
    expect(replace).toHaveBeenCalledWith("/acme/inventory/movements?locationId=w1", { scroll: false });
  });

  it("a user who may not read products gets no product box instead of a failed page", () => {
    renderForm({ productOptions: [] });
    expect(screen.queryByLabelText("Product")).toBeNull();
  });

  it("shows the reason from the URL and changes it", () => {
    renderForm({ urlFilters: { reasonCode: "DAMAGE" } });
    expect((screen.getByLabelText("Reason") as HTMLSelectElement).value).toBe("DAMAGE");
    fireEvent.change(screen.getByLabelText("Reason"), { target: { value: "" } });
    expect(replace).toHaveBeenCalledWith("/acme/inventory/movements?locationId=w1", { scroll: false });
  });
});
