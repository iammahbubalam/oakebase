import { describe, expect, it } from "vitest";
import {
  newOrgUnitFormSchema,
  orgUnitFormDefaults,
  orgUnitFormSchema,
  orgUnitToFormValues,
  toCreateOrgUnitRequest,
  toUpdateOrgUnitRequest,
  type OrgUnitFormValues,
} from "./schemas";
import type { OrgUnitRow } from "./mappers";

const valid = (over: Partial<OrgUnitFormValues> = {}): OrgUnitFormValues => ({
  ...orgUnitFormDefaults(),
  code: "dhk",
  name: " Dhaka ",
  kind: "region",
  ...over,
});
const issue = (values: OrgUnitFormValues, path: string, schema = newOrgUnitFormSchema()) =>
  schema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("the org unit form", () => {
  it("needs a name and a kind; the code only when new", () => {
    expect(newOrgUnitFormSchema().safeParse(valid()).success).toBe(true);
    expect(issue(valid({ name: "" }), "name")).toBe("Enter a name.");
    expect(issue(valid({ kind: " " }), "kind")).toMatch(/what kind/);
    expect(issue(valid({ kind: "x".repeat(31) }), "kind")).toMatch(/At most 30/);
    expect(issue(valid({ code: "" }), "code")).toBe("Enter a code.");
    expect(orgUnitFormSchema.safeParse(valid({ code: "" })).success).toBe(true);
  });

  it("requests: code and kind upper-cased, no parent means top level; update never sends the code", () => {
    expect(toCreateOrgUnitRequest(valid({ parentOrgUnitId: "p-1" }), "org-1")).toEqual({
      organizationId: "org-1",
      code: "DHK",
      kind: "REGION",
      name: "Dhaka",
      parentOrgUnitId: "p-1",
    });
    expect(toCreateOrgUnitRequest(valid(), "org-1").parentOrgUnitId).toBeUndefined();
    expect(toUpdateOrgUnitRequest(valid())).toEqual({
      kind: "REGION",
      name: "Dhaka",
      parentOrgUnitId: undefined,
    });
  });

  it("an existing unit's kind is shown in readable words and saved back in the stored form", () => {
    const row = {
      code: "GB",
      name: "Gulshan branch",
      kind: "BRANCH",
      parentOrgUnitId: "g",
    } as unknown as OrgUnitRow;
    const values = orgUnitToFormValues(row);
    expect(values).toMatchObject({ kind: "Branch", parentOrgUnitId: "g" });
    expect(toUpdateOrgUnitRequest(values).kind).toBe("BRANCH");
  });
});
