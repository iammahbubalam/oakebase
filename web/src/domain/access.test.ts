import { describe, expect, it } from "vitest";
import { Permission } from "@/generated/permissions";
import {
  access,
  can,
  canAnywhere,
  locationCan,
  offer,
  type Grant,
  type Session,
  type Structure,
} from "./access";

/*
 * The demo company's shape (guide §5): Region Dhaka ▸ Area Gulshan ▸ Gulshan Branch operates Gulshan Shop (which has a back
 * room); Region Chattogram operates Chattogram Shop; Dhaka also operates the wholesale store and the central warehouse.
 */
const ORG = "org-1";
const OTHER_ORG = "org-2";

const structure: Structure = {
  organizationId: ORG,
  orgUnits: new Map([
    ["region-dhaka", { parentOrgUnitId: null }],
    ["area-gulshan", { parentOrgUnitId: "region-dhaka" }],
    ["branch-gulshan", { parentOrgUnitId: "area-gulshan" }],
    ["region-ctg", { parentOrgUnitId: null }],
  ]),
  locations: new Map([
    ["gulshan-shop", { parentLocationId: null, effectiveOrgUnitId: "branch-gulshan" }],
    // The back room has no org unit of its own: the server resolved the shop's.
    ["gulshan-back-room", { parentLocationId: "gulshan-shop", effectiveOrgUnitId: "branch-gulshan" }],
    ["wholesale", { parentLocationId: null, effectiveOrgUnitId: "region-dhaka" }],
    ["central", { parentLocationId: null, effectiveOrgUnitId: "region-dhaka" }],
    ["ctg-shop", { parentLocationId: null, effectiveOrgUnitId: "region-ctg" }],
    ["floating", { parentLocationId: null, effectiveOrgUnitId: null }],
  ]),
};

const session = (grants: Grant[], over: Partial<Session> = {}): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin: false,
  organization: { id: ORG, code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  structure,
  ...over,
});
const grant = (
  scopeType: Grant["scopeType"],
  scopeId: string,
  permission: string = Permission.SALES_SELL,
): Grant => ({
  permission,
  scopeType,
  scopeId,
});

const location = (id: string, stampedOrgUnitId?: string | null) =>
  ({ type: "LOCATION", id, organizationId: ORG, stampedOrgUnitId }) as const;
const orgUnit = (id: string) => ({ type: "ORG_UNIT", id, organizationId: ORG }) as const;
const org = { type: "ORGANIZATION", id: ORG } as const;
const SELL = Permission.SALES_SELL;

describe("the six cases of the adoption checklist", () => {
  it("1. a grant at an org unit reaches a location through TWO nested units (Region Dhaka → Area Gulshan → Gulshan Branch → shop)", () => {
    expect(access(session([grant("ORG_UNIT", "region-dhaka")]), SELL, location("gulshan-shop"))).toBe("yes");
    expect(access(session([grant("ORG_UNIT", "area-gulshan")]), SELL, location("gulshan-shop"))).toBe("yes");
  });

  it("2. a grant at a parent location covers a child location (shop → its back room)", () => {
    expect(access(session([grant("LOCATION", "gulshan-shop")]), SELL, location("gulshan-back-room"))).toBe(
      "yes",
    );
  });

  it("3. a sibling location is not covered", () => {
    const shopManager = session([grant("LOCATION", "gulshan-shop")]);
    expect(access(shopManager, SELL, location("wholesale"))).toBe("no");
    expect(access(shopManager, SELL, location("ctg-shop"))).toBe("no");
    // Same region does not make a sibling shop reachable from a single location grant.
    expect(access(session([grant("LOCATION", "wholesale")]), SELL, location("central"))).toBe("no");
  });

  it("4. an organization grant covers every location and org unit of that organization — and nothing of another", () => {
    const admin = session([grant("ORGANIZATION", ORG)]);
    for (const id of ["gulshan-shop", "ctg-shop", "floating"])
      expect(access(admin, SELL, location(id))).toBe("yes");
    expect(access(admin, SELL, orgUnit("region-ctg"))).toBe("yes");
    expect(access(admin, SELL, org)).toBe("yes");
    expect(access(admin, SELL, { type: "LOCATION", id: "x", organizationId: OTHER_ORG })).toBe("no");
  });

  it("5. a super admin with EMPTY grants may do everything; a non-super-admin with empty grants nothing", () => {
    expect(access(session([], { superAdmin: true }), SELL, location("ctg-shop"))).toBe("yes");
    expect(
      access(session([], { superAdmin: true }), SELL, {
        type: "LOCATION",
        id: "x",
        organizationId: OTHER_ORG,
      }),
    ).toBe("yes");
    expect(access(session([]), SELL, location("ctg-shop"))).toBe("no");
  });

  it("6. a grant at a child never covers its parent (location or org unit)", () => {
    expect(access(session([grant("LOCATION", "gulshan-back-room")]), SELL, location("gulshan-shop"))).toBe(
      "no",
    );
    expect(access(session([grant("ORG_UNIT", "branch-gulshan")]), SELL, orgUnit("area-gulshan"))).toBe("no");
    expect(access(session([grant("ORG_UNIT", "area-gulshan")]), SELL, orgUnit("region-dhaka"))).toBe("no");
    expect(access(session([grant("LOCATION", "gulshan-shop")]), SELL, org)).toBe("no");
  });
});

describe("the rest of the rule", () => {
  it("the right scope with the wrong permission is a no", () => {
    expect(
      access(
        session([grant("ORG_UNIT", "region-dhaka", Permission.SALES_READ)]),
        SELL,
        location("gulshan-shop"),
      ),
    ).toBe("no");
  });

  it("a region reaches its own places and not the other region's", () => {
    const regional = session([grant("ORG_UNIT", "region-dhaka")]);
    expect(access(regional, SELL, location("wholesale"))).toBe("yes");
    expect(access(regional, SELL, location("central"))).toBe("yes");
    expect(access(regional, SELL, location("ctg-shop"))).toBe("no");
    expect(access(regional, SELL, orgUnit("area-gulshan"))).toBe("yes");
    expect(access(regional, SELL, orgUnit("region-ctg"))).toBe("no");
  });

  it("an exact grant on the place needs no structure at all", () => {
    expect(
      access(
        session([grant("LOCATION", "gulshan-shop")], { structure: null }),
        SELL,
        location("gulshan-shop"),
      ),
    ).toBe("yes");
    expect(
      access(
        session([grant("ORG_UNIT", "region-dhaka")], { structure: null }),
        SELL,
        orgUnit("region-dhaka"),
      ),
    ).toBe("yes");
  });

  it("an organization grant and a missing grant are decided without the structure", () => {
    expect(
      access(session([grant("ORGANIZATION", ORG)], { structure: null }), SELL, location("gulshan-shop")),
    ).toBe("yes");
    expect(
      access(
        session([grant("ORGANIZATION", ORG)], { structure: null }),
        Permission.SALES_READ,
        location("gulshan-shop"),
      ),
    ).toBe("no");
  });

  it("an org-unit grant with no readable structure is UNKNOWN — offered, the server decides (guide §3.7 step 5)", () => {
    const blind = session([grant("ORG_UNIT", "region-dhaka")], { structure: null });
    expect(access(blind, SELL, location("gulshan-shop"))).toBe("unknown");
    expect(can(blind, SELL, location("gulshan-shop"))).toBe(true);
  });

  it("the structure of another organization is never used", () => {
    const other = session([grant("ORG_UNIT", "region-dhaka")], {
      structure: { ...structure, organizationId: OTHER_ORG },
    });
    expect(access(other, SELL, location("gulshan-shop"))).toBe("unknown");
  });

  it("a place missing from the structure is unknown when a tree grant could cover it, a no when none could", () => {
    expect(access(session([grant("ORG_UNIT", "region-dhaka")]), SELL, location("brand-new"))).toBe("unknown");
    expect(access(session([grant("LOCATION", "wholesale")]), SELL, location("brand-new"))).toBe("unknown");
    // …but a grant that is simply for another permission cannot cover anything.
    expect(
      access(
        session([grant("ORG_UNIT", "region-dhaka", Permission.SALES_READ)]),
        SELL,
        location("brand-new"),
      ),
    ).toBe("no");
  });

  it("the document's stamped org unit is a fallback only for a place the structure does not know", () => {
    const regional = session([grant("ORG_UNIT", "region-dhaka")]);
    expect(access(regional, SELL, location("brand-new", "region-dhaka"))).toBe("yes");
    // The structure wins when it knows the place: a stale stamp of Chattogram does not move the shop.
    expect(access(regional, SELL, location("gulshan-shop", "region-ctg"))).toBe("yes");
    expect(
      access(session([grant("ORG_UNIT", "region-ctg")]), SELL, location("gulshan-shop", "region-ctg")),
    ).toBe("no");
  });

  it("a place with no org unit is reached by an exact or organization grant, not by any unit", () => {
    expect(access(session([grant("ORG_UNIT", "region-dhaka")]), SELL, location("floating"))).toBe("no");
    expect(access(session([grant("LOCATION", "floating")]), SELL, location("floating"))).toBe("yes");
  });

  it("uses the server's effective org unit and does not recompute it from the parent", () => {
    // The back room's own edge says branch-gulshan even though a recompute from its parent would too — prove it is read, not derived:
    const odd: Structure = {
      ...structure,
      locations: new Map([
        ...structure.locations,
        ["odd", { parentLocationId: "gulshan-shop", effectiveOrgUnitId: "region-ctg" }],
      ]),
    };
    const ctg = session([grant("ORG_UNIT", "region-ctg")], { structure: odd });
    expect(access(ctg, SELL, location("odd"))).toBe("yes");
  });

  it("a cycle or an over-deep tree terminates and is unknown, never a hang or a yes", () => {
    const loop: Structure = {
      organizationId: ORG,
      orgUnits: new Map([
        ["u1", { parentOrgUnitId: "u2" }],
        ["u2", { parentOrgUnitId: "u1" }],
      ]),
      locations: new Map([
        ["a", { parentLocationId: "b", effectiveOrgUnitId: null }],
        ["b", { parentLocationId: "a", effectiveOrgUnitId: null }],
        ["c", { parentLocationId: null, effectiveOrgUnitId: "u1" }],
      ]),
    };
    expect(access(session([grant("LOCATION", "zzz")], { structure: loop }), SELL, location("a"))).toBe(
      "unknown",
    );
    expect(access(session([grant("ORG_UNIT", "zzz")], { structure: loop }), SELL, location("c"))).toBe(
      "unknown",
    );
    expect(access(session([grant("ORG_UNIT", "u2")], { structure: loop }), SELL, location("c"))).toBe("yes");
    const deep = new Map(
      Array.from({ length: 40 }, (_, i) => [
        `d${i}`,
        { parentLocationId: i === 0 ? null : `d${i - 1}`, effectiveOrgUnitId: null },
      ]),
    );
    expect(
      access(
        session([grant("LOCATION", "zzz")], { structure: { ...structure, locations: deep } }),
        SELL,
        location("d39"),
      ),
    ).toBe("unknown");
  });

  it("can() offers everything except a definite no", () => {
    expect(can(session([]), SELL, location("gulshan-shop"))).toBe(false);
    expect(can(session([grant("LOCATION", "gulshan-shop")]), SELL, location("gulshan-shop"))).toBe(true);
  });
});

describe("canAnywhere — menus and sections, never buttons", () => {
  it("is true for a super admin, an organization grant, and a location or org-unit grant in the user's own organization", () => {
    expect(canAnywhere(session([], { superAdmin: true }), SELL, ORG)).toBe(true);
    expect(canAnywhere(session([grant("ORGANIZATION", ORG)]), SELL, ORG)).toBe(true);
    expect(canAnywhere(session([grant("LOCATION", "gulshan-shop")]), SELL, ORG)).toBe(true);
    expect(canAnywhere(session([grant("ORG_UNIT", "region-dhaka")]), SELL, ORG)).toBe(true);
  });

  it("is false for another permission, no grants, or another organization", () => {
    expect(canAnywhere(session([grant("LOCATION", "gulshan-shop", Permission.SALES_READ)]), SELL, ORG)).toBe(
      false,
    );
    expect(canAnywhere(session([]), SELL, ORG)).toBe(false);
    expect(canAnywhere(session([grant("LOCATION", "gulshan-shop")]), SELL, OTHER_ORG)).toBe(false);
    expect(canAnywhere(session([grant("ORGANIZATION", OTHER_ORG)]), SELL, ORG)).toBe(false);
  });
});

describe("the two keys (rule 18)", () => {
  it("offer(): no permission hides, permission without the capability shows it disabled, both enable", () => {
    expect(offer(false, true)).toBe("hidden");
    expect(offer(false, false)).toBe("hidden");
    expect(offer(true, false)).toBe("not-set-up");
    expect(offer(true, true)).toBe("enabled");
  });

  it("locationCan() reads the capability list and ignores strings it does not know", () => {
    const shop = { capabilities: ["HOLD_STOCK", "SELL", "PRODUCE"] };
    expect(locationCan(shop, "SELL")).toBe(true);
    expect(locationCan(shop, "RECEIVE")).toBe(false);
    expect(locationCan({ capabilities: [] }, "HOLD_STOCK")).toBe(false);
  });
});

describe("never from below, even when the tree is unknown", () => {
  it("a grant at a location can not cover an org unit — a unit contains places, not the other way round", () => {
    const blind = session([grant("LOCATION", "gulshan-shop")], { structure: null });
    expect(access(blind, SELL, orgUnit("branch-gulshan"))).toBe("no");
    expect(access(session([grant("LOCATION", "gulshan-shop")]), SELL, orgUnit("branch-gulshan"))).toBe("no");
  });

  it("but an org-unit grant against an unknown tree is still only 'unknown' for another unit", () => {
    const blind = session([grant("ORG_UNIT", "region-dhaka")], { structure: null });
    expect(access(blind, SELL, orgUnit("branch-gulshan"))).toBe("unknown");
  });
});
