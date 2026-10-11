import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SelectFilter } from "./select-filter.client";

const replace = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/acme/purchasing/orders",
  useSearchParams: () => new URLSearchParams("q=tea"),
}));

const options = [
  { value: "DRAFT", label: "Draft" },
  { value: "RECEIVED", label: "Received" },
];

afterEach(() => {
  cleanup();
  replace.mockReset();
});

describe("SelectFilter", () => {
  it("is reachable by its label and shows the chosen option", () => {
    render(<SelectFilter label="Status" param="status" value="RECEIVED" options={options} />);
    expect((screen.getByLabelText("Status") as HTMLSelectElement).value).toBe("RECEIVED");
  });

  it("choosing an option puts its value in the URL and keeps the other parameters", () => {
    render(<SelectFilter label="Status" param="status" options={options} />);
    fireEvent.change(screen.getByLabelText("Status"), { target: { value: "DRAFT" } });
    expect(replace).toHaveBeenCalledWith("/acme/purchasing/orders?q=tea&status=DRAFT", { scroll: false });
  });

  it("'All' removes the filter", () => {
    render(<SelectFilter label="Status" param="status" value="DRAFT" options={options} />);
    fireEvent.change(screen.getByLabelText("Status"), { target: { value: "" } });
    expect(replace).toHaveBeenCalledWith("/acme/purchasing/orders?q=tea", { scroll: false });
  });

  it("a value that is not among the options (a stale link) shows as All", () => {
    render(<SelectFilter label="Status" param="status" value="OLD_STATUS" options={options} />);
    expect((screen.getByLabelText("Status") as HTMLSelectElement).value).toBe("");
  });

  it("the 'All' label can be changed", () => {
    render(
      <SelectFilter label="Warehouse" param="warehouseId" options={options} allLabel="Every warehouse" />,
    );
    expect(screen.getByRole("option", { name: "Every warehouse" })).toBeTruthy();
  });

  it("a required filter has no 'All' and shows the first option when none is chosen", () => {
    render(<SelectFilter label="Warehouse" param="warehouseId" options={options} required />);
    expect(screen.queryByRole("option", { name: "All" })).toBeNull();
    expect((screen.getByLabelText("Warehouse") as HTMLSelectElement).value).toBe("DRAFT");
  });
});
