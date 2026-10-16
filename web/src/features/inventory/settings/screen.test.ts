import { describe, expect, it } from "vitest";
import type { Grant, Session } from "@/domain/access";
import type { LocationOption } from "@/features/organization/server";
import type { StockLocation } from "../locations/mappers";
import { buildStockRulesRows } from "./screen";

// The screen imports organization's server surface; the pieces it needs are pure.
const ORG = "org-1";
const place = (id: string, name: string): StockLocation => ({
  id,
  code: id.toUpperCase(),
  name,
  label: name,
  typeCode: null,
});
const option = (id: string, parent: string | null, unit: string | null, depth: number): LocationOption => ({
  id,
  code: id,
  name: id,
  label: id,
  typeCode: null,
  capabilities: ["HOLD_STOCK"],
  parentLocationId: parent,
  orgUnitId: unit,
  depth,
  status: "ACTIVE",
  system: false,
});
const places = [place("back", "Back room"), place("shop", "Gulshan shop"), place("far", "Chattogram shop")];
const tree = [
  option("far", null, "south", 0),
  option("shop", null, "north", 0),
  option("back", "shop", "north", 1),
];
const session = (grants: Grant[], withTree = true): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin: false,
  organization: { id: ORG, code: "D", name: "D", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  structure: withTree
    ? {
        organizationId: ORG,
        locations: new Map(
          tree.map((o) => [o.id, { parentLocationId: o.parentLocationId, effectiveOrgUnitId: o.orgUnitId }]),
        ),
        orgUnits: new Map([
          ["north", { parentOrgUnitId: null }],
          ["south", { parentOrgUnitId: null }],
        ]),
      }
    : null,
});
const manage = (scopeType: Grant["scopeType"], scopeId: string): Grant => ({
  permission: "INVENTORY.SETTINGS_MANAGE",
  scopeType,
  scopeId,
});
const rowsFor = (s: Session, t = tree) => buildStockRulesRows(s, ORG, places, t);

describe("the Stock rules rows", () => {
  it("come in tree order, indented, falling back to name order for places the tree does not know", () => {
    expect(rowsFor(session([manage("ORGANIZATION", ORG)])).map((r) => [r.id, r.depth])).toEqual([
      ["far", 0],
      ["shop", 0],
      ["back", 1],
    ]);
    expect(rowsFor(session([manage("ORGANIZATION", ORG)], false), []).map((r) => r.id)).toEqual(
      ["far", "shop", "back"].sort((a, b) =>
        places.find((p) => p.id === a)!.name.localeCompare(places.find((p) => p.id === b)!.name),
      ),
    );
  });

  it("the rules are managed at the place's CONTAINER: a shop's own manager may not change the shop's rules, but may change its back room's", () => {
    const rows = rowsFor(session([manage("LOCATION", "shop")]));
    expect(rows.find((r) => r.id === "shop")?.canManage).toBe(false);
    expect(rows.find((r) => r.id === "back")?.canManage).toBe(true);
    expect(rows.find((r) => r.id === "far")?.canManage).toBe(false);
  });

  it("an org unit's manager changes the rules of the places it operates, and an administrator everywhere", () => {
    const regional = rowsFor(session([manage("ORG_UNIT", "north")]));
    expect(regional.map((r) => [r.id, r.canManage])).toEqual([
      ["far", false],
      ["shop", true],
      ["back", true],
    ]);
    expect(rowsFor(session([manage("ORGANIZATION", ORG)])).every((r) => r.canManage)).toBe(true);
  });

  it("without the tree, a person with a grant at a place is offered it and the server decides", () => {
    const rows = rowsFor(session([manage("LOCATION", "shop")], false), []);
    expect(rows.find((r) => r.id === "shop")?.canManage).toBe(true);
    // The tree is unknown, so a grant at another place cannot be ruled out: offered, and the server answers.
    expect(rows.find((r) => r.id === "far")?.canManage).toBe(true);
    expect(rowsFor(session([], false), []).every((r) => !r.canManage)).toBe(true);
  });
});
