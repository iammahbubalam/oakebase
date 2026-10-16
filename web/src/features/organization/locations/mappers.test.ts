import { describe, expect, it } from "vitest";
import { locationChoices, selectableLocations, toLocationOptions, type LocationView } from "./mappers";

const view = (over: Partial<LocationView>): LocationView => ({
  id: "l",
  organizationId: "o",
  parentLocationId: null,
  usage: "INTERNAL",
  locationTypeId: "t",
  typeCode: "STORE",
  operatedByOrgUnitId: null,
  effectiveOrgUnitId: null,
  code: "L",
  name: "L",
  address: {} as never,
  phone: null,
  email: null,
  capabilities: ["HOLD_STOCK"],
  status: "ACTIVE",
  version: 0,
  ...over,
});

describe("locations as options", () => {
  it("come in tree order, indented, each level by name", () => {
    const options = toLocationOptions([
      view({ id: "back", name: "Back room", code: "BR", parentLocationId: "shop" }),
      view({ id: "shop", name: "Gulshan shop", code: "GUL" }),
      view({ id: "aaa", name: "Airport", code: "AIR" }),
    ]);
    expect(options.map((o) => [o.id, o.depth])).toEqual([
      ["aaa", 0],
      ["shop", 0],
      ["back", 1],
    ]);
    expect(options[1]?.label).toBe("Gulshan shop (GUL)");
  });

  it("a place whose parent the caller cannot reach is a root, and a loop cannot hang the walk", () => {
    expect(
      toLocationOptions([view({ id: "child", parentLocationId: "hidden-parent" })]).map((o) => o.depth),
    ).toEqual([0]);
    const loop = toLocationOptions([
      view({ id: "a", parentLocationId: "b" }),
      view({ id: "b", parentLocationId: "a" }),
    ]);
    expect(loop).toEqual([]);
  });

  it("the org unit is the server's effective one", () => {
    expect(toLocationOptions([view({ effectiveOrgUnitId: "region" })])[0]?.orgUnitId).toBe("region");
  });
});

describe("which places may be offered for a new document", () => {
  const all = toLocationOptions([
    view({ id: "shop", capabilities: ["HOLD_STOCK", "SELL"] }),
    view({ id: "wh", code: "WH", name: "Warehouse", capabilities: ["HOLD_STOCK", "RECEIVE"] }),
    view({ id: "old", code: "OLD", name: "Old", status: "ARCHIVED", capabilities: ["SELL"] }),
    view({ id: "transit", code: "TR", name: "In transit", usage: "TRANSIT", capabilities: ["HOLD_STOCK"] }),
  ]);

  it("leaves out archived places and the system in-transit place", () => {
    expect(
      selectableLocations(all)
        .map((o) => o.id)
        .sort(),
    ).toEqual(["shop", "wh"]);
  });

  it("filters by capability, never by the type's name", () => {
    expect(selectableLocations(all, "SELL").map((o) => o.id)).toEqual(["shop"]);
    expect(selectableLocations(all, "RECEIVE").map((o) => o.id)).toEqual(["wh"]);
  });
});

describe("the places offered on a form (two keys)", () => {
  const options = toLocationOptions([
    view({ id: "shop", code: "SH", name: "Shop", capabilities: ["HOLD_STOCK", "SELL"] }),
    view({ id: "wh", code: "WH", name: "Warehouse", capabilities: ["HOLD_STOCK"] }),
    view({ id: "other", code: "OT", name: "Other shop", capabilities: ["SELL"] }),
  ]);
  const rule = {
    capability: "SELL",
    notSetUp: "isn't set up to sell",
    permitted: (id: string) => id !== "other",
  } as const;

  it("lists a permitted, able place plainly and a permitted, unable place disabled with the reason", () => {
    expect(locationChoices(options, rule)).toEqual([
      { id: "shop", label: "Shop (SH)", depth: 0 },
      { id: "wh", label: "Warehouse (WH)", depth: 0, disabledReason: "isn't set up to sell" },
    ]);
  });

  it("leaves out a place the person may not use, whether or not it is able — and never says why", () => {
    expect(locationChoices(options, rule).map((c) => c.id)).not.toContain("other");
  });
});
