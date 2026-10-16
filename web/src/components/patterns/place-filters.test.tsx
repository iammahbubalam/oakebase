import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { PlaceFilters } from "./place-filters";

vi.mock("next/navigation", () => ({
  usePathname: () => "/demo/sales/orders",
  useRouter: () => ({ replace: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
}));

const places = [{ value: "shop", label: "Gulshan shop (GUL)" }];
const units = [{ value: "north", label: "North (N)" }];

describe("PlaceFilters", () => {
  afterEach(cleanup);

  it("offers a place filter, and an org unit filter when the person can read some units", () => {
    render(<PlaceFilters places={places} orgUnits={units} locationId={undefined} orgUnitId={undefined} />);
    expect(screen.getByLabelText("Place")).toBeTruthy();
    expect(screen.getByLabelText("Org unit")).toBeTruthy();
  });

  it("leaves the org unit filter out when there are no units to choose — not an empty select", () => {
    render(<PlaceFilters places={places} orgUnits={[]} locationId="shop" orgUnitId={undefined} />);
    expect((screen.getByLabelText("Place") as HTMLSelectElement).value).toBe("shop");
    expect(screen.queryByLabelText("Org unit")).toBeNull();
  });
});
