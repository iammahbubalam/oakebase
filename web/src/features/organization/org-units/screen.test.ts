import { describe, expect, it } from "vitest";
import type { Grant, Session } from "@/domain/access";
import type { OrgUnitView } from "@/data/session/structure";
import { toOrgUnitRows } from "./mappers";
import { buildOrgUnitsScreen } from "./screen";

const ORG = "org-1";
const unit = (over: Partial<OrgUnitView>): OrgUnitView => ({
  id: "u",
  organizationId: ORG,
  parentOrgUnitId: null,
  kind: "REGION",
  code: "U",
  name: "U",
  status: "ACTIVE",
  version: 2,
  ...over,
});
const units = [
  unit({ id: "dhaka", code: "DHK", name: "Dhaka" }),
  unit({ id: "gulshan", code: "GUL", name: "Gulshan", kind: "AREA", parentOrgUnitId: "dhaka" }),
  unit({ id: "branch", code: "GB", name: "Gulshan branch", kind: "BRANCH", parentOrgUnitId: "gulshan" }),
  unit({ id: "ctg", code: "CTG", name: "Chattogram" }),
  unit({ id: "old", code: "OLD", name: "Old", status: "ARCHIVED" }),
];
const session = (grants: Grant[], superAdmin = false): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin,
  organization: { id: ORG, code: "D", name: "D", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  structure: {
    organizationId: ORG,
    locations: new Map(),
    orgUnits: new Map(units.map((u) => [u.id, { parentOrgUnitId: u.parentOrgUnitId }])),
  },
});
const MANAGE = "ORGANIZATION.ORG_UNIT_MANAGE";
const g = (scopeType: Grant["scopeType"], scopeId: string): Grant => ({
  permission: MANAGE,
  scopeType,
  scopeId,
});
const row = (screen: ReturnType<typeof buildOrgUnitsScreen>, id: string) =>
  screen.rows.find((r) => r.id === id)!;

describe("org unit rows", () => {
  it("come in tree order with depth, the parent's name and everything beneath", () => {
    const rows = toOrgUnitRows(units);
    expect(rows.map((r) => [r.id, r.depth])).toEqual([
      ["ctg", 0],
      ["dhaka", 0],
      ["gulshan", 1],
      ["branch", 2],
      ["old", 0],
    ]);
    expect(rows.find((r) => r.id === "gulshan")).toMatchObject({
      parentName: "Dhaka",
      descendantIds: ["branch"],
    });
    expect(rows.find((r) => r.id === "dhaka")?.descendantIds).toEqual(["gulshan", "branch"]);
  });
});

describe("the Org units screen's authority (guide §4: the unit's parent, else the organization)", () => {
  it("an administrator manages every unit and may create at the top", () => {
    const screen = buildOrgUnitsScreen(session([g("ORGANIZATION", ORG)]), ORG, units);
    expect(screen.rows.every((r) => r.canManage)).toBe(true);
    expect(screen.form.canTopLevel).toBe(true);
    expect(screen.canCreate).toBe(true);
  });

  it("holding a region lets you manage what is inside it, not the region itself and not another region", () => {
    const screen = buildOrgUnitsScreen(session([g("ORG_UNIT", "dhaka")]), ORG, units);
    expect(row(screen, "gulshan").canManage).toBe(true);
    expect(row(screen, "branch").canManage).toBe(true);
    expect(row(screen, "dhaka").canManage).toBe(false);
    expect(row(screen, "ctg").canManage).toBe(false);
    expect(screen.form.canTopLevel).toBe(false);
  });

  it("destinations are only active units the person may manage under", () => {
    const screen = buildOrgUnitsScreen(session([g("ORG_UNIT", "dhaka")]), ORG, units);
    expect(screen.form.parents.map((p) => p.id)).toEqual(["dhaka", "gulshan", "branch"]);
    const admin = buildOrgUnitsScreen(session([g("ORGANIZATION", ORG)]), ORG, units);
    expect(admin.form.parents.map((p) => p.id)).not.toContain("old");
  });

  it("a super admin and a read-only person differ as expected", () => {
    expect(buildOrgUnitsScreen(session([], true), ORG, units).rows.every((r) => r.canManage)).toBe(true);
    const reader = buildOrgUnitsScreen(
      session([{ permission: "ORGANIZATION.ORG_UNIT_READ", scopeType: "ORGANIZATION", scopeId: ORG }]),
      ORG,
      units,
    );
    expect(reader.canCreate).toBe(false);
    expect(reader.rows.some((r) => r.canManage)).toBe(false);
  });
});
