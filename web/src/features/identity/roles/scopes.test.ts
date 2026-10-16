import { describe, expect, it } from "vitest";
import type { Grant, Session } from "@/domain/access";
import type { LocationView, OrgUnitView } from "@/data/session/structure";
import { grantablePermissions } from "./policies";
import { buildStructure } from "@/data/session/structure";
import { buildAssignScopes } from "./scopes";

const ORG = "org-1";
const loc = (over: Partial<LocationView>): LocationView => ({
  id: "l",
  organizationId: ORG,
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
  capabilities: [],
  status: "ACTIVE",
  version: 0,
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
const data = {
  locations: [
    loc({ id: "gul", code: "GUL", name: "Gulshan shop", effectiveOrgUnitId: "north" }),
    loc({ id: "back", code: "BR", name: "Back room", parentLocationId: "gul", effectiveOrgUnitId: "north" }),
    loc({ id: "ctg", code: "CTG", name: "Chattogram shop", effectiveOrgUnitId: "south" }),
    loc({ id: "old", code: "OLD", name: "Old", status: "ARCHIVED", effectiveOrgUnitId: "north" }),
    loc({ id: "transit", code: "TRN", name: "In transit", usage: "TRANSIT" }),
  ],
  orgUnits: [
    unit({ id: "north", code: "N", name: "North" }),
    unit({ id: "area", code: "AR", name: "Area", parentOrgUnitId: "north" }),
    unit({ id: "south", code: "S", name: "South" }),
    unit({ id: "gone", code: "G", name: "Gone", status: "ARCHIVED" }),
  ],
};
const session = (grants: Grant[], superAdmin = false): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin,
  organization: { id: ORG, code: "D", name: "D", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  // The tree is known, so a grant at one place is not mistaken for a grant at another.
  structure: buildStructure(ORG, data),
});
const assign = (scopeType: Grant["scopeType"], scopeId: string): Grant => ({
  permission: "IDENTITY.ROLE_ASSIGN",
  scopeType,
  scopeId,
});

describe("where a person may grant a role (guide R1: ROLE_ASSIGN at the scope being granted)", () => {
  it("an administrator with ROLE_ASSIGN over the organization may choose every scope, each with what it covers today", () => {
    const scopes = buildAssignScopes(session([assign("ORGANIZATION", ORG)]), ORG, data);
    expect(scopes.organization).toBe(true);
    expect(scopes.orgUnits.map((u) => u.label)).toEqual([
      "North (N) — covers 2 places",
      "Area (AR) — covers 0 places",
      "South (S) — covers 1 place",
    ]);
    expect(scopes.locations.map((l) => l.label)).toEqual([
      "Chattogram shop (CTG) — covers 1 place",
      "Gulshan shop (GUL) — covers 2 places",
      "Back room (BR) — covers 1 place",
    ]);
  });

  it("never offers an archived place or unit, or the system in-transit place — and does not count them as covered", () => {
    const scopes = buildAssignScopes(session([assign("ORGANIZATION", ORG)]), ORG, data);
    expect(scopes.locations.map((l) => l.id)).not.toContain("old");
    expect(scopes.locations.map((l) => l.id)).not.toContain("transit");
    expect(scopes.orgUnits.map((u) => u.id)).not.toContain("gone");
    expect(scopes.orgUnits[0]?.label).toContain("covers 2 places"); // gul + back; the archived one is not counted
  });

  it("someone who may staff one shop may choose that shop and what is inside it — not the organization, not an org unit", () => {
    const scopes = buildAssignScopes(session([assign("LOCATION", "gul")]), ORG, data);
    expect(scopes.organization).toBe(false);
    expect(scopes.orgUnits).toEqual([]);
    expect(scopes.locations.map((l) => l.id)).toEqual(["gul", "back"]);
  });

  it("an org unit manager may choose the unit and the units under it, and the places beneath", () => {
    const scopes = buildAssignScopes(session([assign("ORG_UNIT", "north")]), ORG, data);
    expect(scopes.organization).toBe(false);
    expect(scopes.orgUnits.map((u) => u.id)).toEqual(["north", "area"]);
    expect(scopes.locations.map((l) => l.id)).toEqual(["gul", "back"]);
  });

  it("a super admin may choose everything; someone holding no ROLE_ASSIGN anywhere may choose nothing", () => {
    expect(buildAssignScopes(session([], true), ORG, data).organization).toBe(true);
    const none = buildAssignScopes(session([]), ORG, data);
    expect(none).toEqual({ organization: false, orgUnits: [], locations: [] });
  });
});

describe("what a person may put in a role (guide R2, R4)", () => {
  it("a super admin may put anything in; the answer is 'all'", () => {
    expect(grantablePermissions(session([], true), ORG)).toBeNull();
  });

  it("anyone else: only what they hold somewhere, and never an access-management permission", () => {
    const held = grantablePermissions(
      session([
        { permission: "SALES.SELL", scopeType: "LOCATION", scopeId: "gul" },
        { permission: "INVENTORY.READ", scopeType: "ORGANIZATION", scopeId: ORG },
        { permission: "IDENTITY.ROLE_ASSIGN", scopeType: "ORGANIZATION", scopeId: ORG },
      ]),
      ORG,
    )!;
    expect([...held].sort()).toEqual(["INVENTORY.READ", "SALES.SELL"]);
  });
});
