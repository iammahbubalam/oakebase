import { describe, expect, it } from "vitest";
import { toOrgUnitOptions, type OrgUnitView } from "./mappers";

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
