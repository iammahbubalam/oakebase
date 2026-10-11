import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PartyFilter } from "./party-filter.client";

const replace = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/acme/purchasing/payments/new",
  useSearchParams: () => new URLSearchParams("documentType=x"),
}));

const options = [
  { id: "s-1", label: "Sylhet Tea Estates" },
  { id: "s-2", label: "Dhaka Dairy" },
];

afterEach(() => {
  cleanup();
  replace.mockReset();
});

describe("PartyFilter", () => {
  it("is reachable by its label and shows the chosen party", () => {
    render(<PartyFilter label="Supplier" param="supplierId" value="s-2" options={options} />);
    expect((screen.getByLabelText("Supplier") as HTMLInputElement).value).toBe("Dhaka Dairy");
  });

  it("choosing a party puts its id in the URL and keeps the other parameters", () => {
    render(<PartyFilter label="Supplier" param="supplierId" options={options} />);
    fireEvent.change(screen.getByLabelText("Supplier"), { target: { value: "Sylhet Tea Estates" } });
    expect(replace).toHaveBeenCalledWith("/acme/purchasing/payments/new?documentType=x&supplierId=s-1", {
      scroll: false,
    });
  });

  it("emptying the box removes the filter; typing half a name does not touch the URL", () => {
    const { rerender } = render(<PartyFilter label="Supplier" param="supplierId" options={options} />);
    fireEvent.change(screen.getByLabelText("Supplier"), { target: { value: "zzz" } });
    expect(replace).not.toHaveBeenCalled();
    rerender(<PartyFilter label="Supplier" param="supplierId" value="s-1" options={options} />);
    fireEvent.change(screen.getByLabelText("Supplier"), { target: { value: "" } });
    expect(replace).toHaveBeenCalledWith("/acme/purchasing/payments/new?documentType=x", { scroll: false });
  });

  it("is left out when the user may not read parties", () => {
    render(<PartyFilter label="Supplier" param="supplierId" options={[]} />);
    expect(screen.queryByLabelText("Supplier")).toBeNull();
  });
});
