import { QueryClientProvider } from "@tanstack/react-query";
import { testQueryClient } from "@test/query-client";
import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { LocationsScreen, ManagedLocation } from "../screen";
import { LocationsPage } from "./locations-page";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn(), message: vi.fn() } }));

const place = (over: Partial<ManagedLocation>): ManagedLocation => ({
  id: "p",
  code: "P",
  name: "Place",
  label: "Place (P)",
  typeCode: "STORE",
  typeName: "Shop",
  typeId: "t",
  capabilities: ["HOLD_STOCK", "SELL"],
  parentLocationId: null,
  parentLabel: null,
  orgUnitId: null,
  operatedByOrgUnitId: null,
  orgUnitName: "North",
  depth: 0,
  status: "ACTIVE",
  system: false,
  address: {
    line1: "12 Mirpur Road",
    line2: null,
    city: "Dhaka",
    district: null,
    postalCode: null,
    country: null,
  },
  phone: null,
  email: null,
  version: 1,
  descendantIds: [],
  canEditBasics: true,
  canManageStructure: true,
  ...over,
});
const screen_ = (rows: ManagedLocation[], canCreate = true): LocationsScreen => ({
  rows,
  canCreate,
  form: { organizationId: "org-1", types: [], parents: [], orgUnits: [], canTopLevel: true },
});
const renderPage = (screen: LocationsScreen) =>
  render(
    <QueryClientProvider client={testQueryClient()}>
      <LocationsPage screen={screen} orgSlug="demo" />
    </QueryClientProvider>,
  );
const rowOf = (code: string) => screen.getByRole("row", { name: new RegExp(`\\b${code}\\b`) });

describe("LocationsPage", () => {
  afterEach(cleanup);

  it("shows each place with what it can do, in words, and its address", () => {
    renderPage(screen_([place({ id: "a", code: "GUL", name: "Gulshan shop" })]));
    const row = within(rowOf("GUL"));
    expect(row.getByText("Holds stock")).toBeTruthy();
    expect(row.getByText("Sells")).toBeTruthy();
    expect(row.getByText("12 Mirpur Road, Dhaka")).toBeTruthy();
    expect(row.getByText("Shop")).toBeTruthy();
  });

  it("offers each person only the actions their authority allows", () => {
    renderPage(
      screen_(
        [
          place({ id: "a", code: "ALL", name: "All", canEditBasics: true, canManageStructure: true }),
          place({ id: "b", code: "OWN", name: "Own", canEditBasics: true, canManageStructure: false }),
          place({ id: "c", code: "NOT", name: "Not mine", canEditBasics: false, canManageStructure: false }),
        ],
        false,
      ),
    );
    expect(within(rowOf("ALL")).getByRole("button", { name: "Edit ALL" })).toBeTruthy();
    expect(within(rowOf("ALL")).getByRole("button", { name: "Archive" })).toBeTruthy();
    expect(within(rowOf("OWN")).getByRole("button", { name: "Edit OWN" })).toBeTruthy();
    expect(within(rowOf("OWN")).queryByRole("button", { name: "Archive" })).toBeNull();
    expect(within(rowOf("NOT")).queryAllByRole("button")).toHaveLength(0);
    expect(screen.queryByRole("button", { name: "New location" })).toBeNull();
  });

  it("the built-in in-transit place is labelled and carries no actions; an archived place can be activated", () => {
    renderPage(
      screen_([
        place({
          id: "t",
          code: "TRN",
          name: "In transit",
          system: true,
          capabilities: [],
          canEditBasics: false,
          canManageStructure: false,
        }),
        place({ id: "o", code: "OLD", name: "Old shop", status: "ARCHIVED" }),
      ]),
    );
    expect(within(rowOf("TRN")).getByText("System place")).toBeTruthy();
    expect(within(rowOf("TRN")).queryAllByRole("button")).toHaveLength(0);
    expect(within(rowOf("OLD")).getByRole("button", { name: "Activate" })).toBeTruthy();
    expect(within(rowOf("OLD")).getByText("Archived")).toBeTruthy();
  });

  it("says so when there is nothing to show, and offers to create the first only to someone who may", () => {
    renderPage(screen_([], true));
    expect(screen.getByText("No locations you can see yet.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "New location" })).toBeTruthy();
  });
});
