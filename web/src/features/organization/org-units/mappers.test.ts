import { describe, expect, it } from "vitest";
import { orgUnitFilterOptions, orgUnitNameOf, toOrgUnitOptions, type OrgUnitView } from "./mappers";

const unit = (over: Partial<OrgUnitView>): OrgUnitView => ({
  id: "u",
  organizationId: "o",
  parentOrgUnitId: null,
  kind: "REGION",
  code: "U",
  name: "U",
  status: "ACTIVE",
  version: 0,
  ...over,
});

describe("org units as options", () => {
  it("come in tree order: Region ▸ Area ▸ Branch, each level by name", () => {
    const options = toOrgUnitOptions([
      unit({ id: "branch", name: "Gulshan Branch", kind: "SHOP", parentOrgUnitId: "area" }),
      unit({ id: "area", name: "Area Gulshan", kind: "AREA", parentOrgUnitId: "region" }),
      unit({ id: "region", name: "Region Dhaka" }),
      unit({ id: "ctg", name: "Region Chattogram" }),
    ]);
    expect(options.map((o) => [o.id, o.depth])).toEqual([
      ["ctg", 0],
      ["region", 0],
      ["area", 1],
      ["branch", 2],
    ]);
  });

  it("a unit whose parent the caller cannot reach is a root; a loop cannot hang", () => {
    expect(toOrgUnitOptions([unit({ id: "x", parentOrgUnitId: "hidden" })]).map((o) => o.depth)).toEqual([0]);
    expect(
      toOrgUnitOptions([unit({ id: "a", parentOrgUnitId: "b" }), unit({ id: "b", parentOrgUnitId: "a" })]),
    ).toEqual([]);
  });
});

describe("org unit names for stamped records", () => {
  it("name the unit when it is known; nothing when none was stamped or the person cannot read units", () => {
    expect(orgUnitNameOf({ u1: "North" }, "u1")).toBe("North");
    expect(orgUnitNameOf({ u1: "North" }, null)).toBeNull();
    expect(orgUnitNameOf({}, "u1")).toBeNull();
  });

  it("filter options come in tree order with the same wording as everywhere", () => {
    const options = toOrgUnitOptions([
      unit({ id: "a", name: "Area", code: "AR", parentOrgUnitId: "r" }),
      unit({ id: "r", name: "Region", code: "RG" }),
    ]);
    expect(orgUnitFilterOptions(options)).toEqual([
      { value: "r", label: "Region (RG)" },
      { value: "a", label: "Area (AR)" },
    ]);
  });
});
