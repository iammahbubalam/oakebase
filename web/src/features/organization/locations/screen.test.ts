import { describe, expect, it } from "vitest";
import type { Grant, Session } from "@/domain/access";
import type { LocationView, OrgUnitView } from "@/data/session/structure";
import type { LocationTypeRow } from "../location-types/mappers";
import { buildLocationsScreen } from "./screen";

const ORG = "org-1";
const loc = (over: Partial<LocationView>): LocationView => ({
  id: "l",
  organizationId: ORG,
  parentLocationId: null,
  usage: "INTERNAL",
  locationTypeId: "t-store",
  typeCode: "STORE",
  operatedByOrgUnitId: null,
  effectiveOrgUnitId: null,
  code: "L",
  name: "L",
  address: { line1: "12 Mirpur Road", city: "Dhaka" } as never,
  phone: null,
  email: null,
  capabilities: ["HOLD_STOCK", "SELL"],
  status: "ACTIVE",
  version: 3,
  ...over,
});
const unit = (over: Partial<OrgUnitView>): OrgUnitView => ({
  id: "u",
  organizationId: ORG,
  parentOrgUnitId: null,
  kind: "REGION",
  code: "U",
  name: "U",
  status: "ACTIVE",
  version: 0,
  ...over,
});
const type = (over: Partial<LocationTypeRow>): LocationTypeRow => ({
  id: "t-store",
  code: "STORE",
  name: "Store",
  capabilities: ["HOLD_STOCK", "SELL", "RECEIVE"],
  system: true,
  status: "ACTIVE",
  version: 0,
  ...over,
});

const locations = [
  loc({
    id: "shop",
    code: "GUL",
    name: "Gulshan shop",
    effectiveOrgUnitId: "north",
    operatedByOrgUnitId: "north",
  }),
  loc({ id: "back", code: "BR", name: "Back room", parentLocationId: "shop", effectiveOrgUnitId: "north" }),
  loc({
    id: "far",
    code: "CTG",
    name: "Chattogram shop",
    effectiveOrgUnitId: "south",
    operatedByOrgUnitId: "south",
  }),
  loc({ id: "old", code: "OLD", name: "Old shop", status: "ARCHIVED" }),
  loc({ id: "transit", code: "TRANSIT", name: "In transit", usage: "TRANSIT", capabilities: [] }),
];
const orgUnits = [
  unit({ id: "north", code: "N", name: "North" }),
  unit({ id: "south", code: "S", name: "South" }),
  unit({ id: "gone", code: "G", name: "Gone", status: "ARCHIVED" }),
];
const types = [type({}), type({ id: "t-old", code: "OLD", name: "Old kind", status: "ARCHIVED" })];
const data = { locations, orgUnits, types };

const session = (grants: Grant[], superAdmin = false): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin,
  organization: { id: ORG, code: "D", name: "D", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  structure: {
    organizationId: ORG,
    locations: new Map(
      locations.map((l) => [
        l.id,
        { parentLocationId: l.parentLocationId, effectiveOrgUnitId: l.effectiveOrgUnitId },
      ]),
    ),
    orgUnits: new Map(orgUnits.map((u) => [u.id, { parentOrgUnitId: u.parentOrgUnitId }])),
  },
});
const MANAGE = "ORGANIZATION.LOCATION_MANAGE";
const g = (scopeType: Grant["scopeType"], scopeId: string): Grant => ({
  permission: MANAGE,
  scopeType,
  scopeId,
});
const row = (screen: ReturnType<typeof buildLocationsScreen>, id: string) =>
  screen.rows.find((r) => r.id === id)!;

describe("the Locations screen's authority (guide §3.10)", () => {
  it("an administrator may change everything — except the system in-transit place, which nobody may", () => {
    const screen = buildLocationsScreen(session([g("ORGANIZATION", ORG)]), ORG, data);
    expect(row(screen, "shop")).toMatchObject({ canEditBasics: true, canManageStructure: true });
    expect(row(screen, "transit")).toMatchObject({ canEditBasics: false, canManageStructure: false });
    expect(screen.canCreate).toBe(true);
    expect(screen.form.canTopLevel).toBe(true);
  });

  it("a super admin is not blocked by an empty grant list", () => {
    const screen = buildLocationsScreen(session([], true), ORG, data);
    expect(row(screen, "far").canManageStructure).toBe(true);
  });

  it("a shop's own manager changes its name and contact, and what is inside it — but not where the shop sits", () => {
    const screen = buildLocationsScreen(session([g("LOCATION", "shop")]), ORG, data);
    expect(row(screen, "shop")).toMatchObject({ canEditBasics: true, canManageStructure: false });
    expect(row(screen, "back")).toMatchObject({ canEditBasics: true, canManageStructure: true }); // its container is the shop
    expect(row(screen, "far")).toMatchObject({ canEditBasics: false, canManageStructure: false });
    expect(screen.form.canTopLevel).toBe(false);
  });

  it("a regional manager holding an org unit manages the places under it, shop included, and nowhere else", () => {
    const screen = buildLocationsScreen(session([g("ORG_UNIT", "north")]), ORG, data);
    expect(row(screen, "shop")).toMatchObject({ canEditBasics: true, canManageStructure: true });
    expect(row(screen, "far")).toMatchObject({ canEditBasics: false, canManageStructure: false });
  });

  it("a move or new place is offered only where the person may manage: parents and org units are narrowed to them", () => {
    const screen = buildLocationsScreen(session([g("LOCATION", "shop")]), ORG, data);
    expect(screen.form.parents.map((p) => p.id)).toEqual(["shop", "back"]);
    expect(screen.form.orgUnits).toEqual([]);
    const regional = buildLocationsScreen(session([g("ORG_UNIT", "north")]), ORG, data);
    expect(regional.form.orgUnits.map((u) => u.id)).toEqual(["north"]);
    expect(regional.form.parents.map((p) => p.id)).toEqual(["shop", "back"]);
  });

  it("never offers an archived place or unit, or the system place, as a destination", () => {
    const screen = buildLocationsScreen(session([g("ORGANIZATION", ORG)]), ORG, data);
    expect(screen.form.parents.map((p) => p.id)).toEqual(["far", "shop", "back"]);
    expect(screen.form.orgUnits.map((u) => u.id)).toEqual(["north", "south"]);
    expect(screen.form.types.map((t) => t.id)).toEqual(["t-store"]);
  });

  it("shows archived places (to activate them) and joins the type's name for display", () => {
    const screen = buildLocationsScreen(session([g("ORGANIZATION", ORG)]), ORG, data);
    expect(row(screen, "old").status).toBe("ARCHIVED");
    expect(row(screen, "shop").typeName).toBe("Store");
    expect(row(screen, "back")).toMatchObject({
      parentLabel: "Gulshan shop",
      orgUnitName: "North",
      depth: 1,
    });
  });

  it("a person who holds no manage permission anywhere gets a read-only screen", () => {
    const screen = buildLocationsScreen(
      session([{ permission: "ORGANIZATION.LOCATION_READ", scopeType: "ORGANIZATION", scopeId: ORG }]),
      ORG,
      data,
    );
    expect(screen.canCreate).toBe(false);
    expect(screen.rows.every((r) => !r.canEditBasics && !r.canManageStructure)).toBe(true);
  });

  it("lists everything inside a place, so a move cannot offer its own sub-places as the new parent", () => {
    const screen = buildLocationsScreen(session([g("ORGANIZATION", ORG)]), ORG, data);
    expect(row(screen, "shop").descendantIds).toEqual(["back"]);
    expect(row(screen, "back").descendantIds).toEqual([]);
  });
});
