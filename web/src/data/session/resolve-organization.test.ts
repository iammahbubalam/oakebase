import { describe, expect, it } from "vitest";
import type { Session } from "@/domain/access";
import { mergeVisible, pickOrganization } from "./resolve-organization";

const view = (id: string, code: string) => ({
  id,
  code,
  name: `${code} Ltd`,
  legalName: null,
  bin: null,
  baseCurrency: "BDT",
  fiscalYearStartMonth: 7,
  timezone: "Asia/Dhaka",
  status: "ACTIVE" as const,
  version: 0,
});
const session = (own: Session["organization"]): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin: false,
  organization: own,
  grants: [],
  structure: null,
});

describe("mergeVisible", () => {
  it("lists what the backend returned, with lower-case slugs, sorted by code", () => {
    const orgs = mergeVisible(
      [view("2", "MAIN"), view("1", "DEMO")],
      session({ id: "1", code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" }),
    );
    expect(orgs.map((o) => o.slug)).toEqual(["demo", "main"]);
    expect(orgs[0]).toMatchObject({ timezone: "Asia/Dhaka", baseCurrency: "BDT" });
  });

  it("adds the user's own organization when they may not read it (single-place staff)", () => {
    const orgs = mergeVisible(
      [],
      session({ id: "1", code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" }),
    );
    // Warehouse staff get the zone and currency from /me (F-002): dates and money format correctly for them too.
    expect(orgs).toEqual([
      { id: "1", code: "DEMO", slug: "demo", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
    ]);
  });

  it("does not list it twice", () => {
    expect(
      mergeVisible(
        [view("1", "DEMO")],
        session({ id: "1", code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" }),
      ),
    ).toHaveLength(1);
  });

  it("a super admin without an organization sees only what the backend lists", () => {
    expect(mergeVisible([view("2", "MAIN")], session(null)).map((o) => o.slug)).toEqual(["main"]);
  });
});

describe("pickOrganization", () => {
  const visible = mergeVisible([view("1", "DEMO"), view("2", "MAIN")], session(null));

  it("finds by slug, whatever the case in the URL", () => {
    expect(pickOrganization(visible, "demo")?.id).toBe("1");
    expect(pickOrganization(visible, "MAIN")?.id).toBe("2");
  });

  it("finds nothing for a code the user may not see", () => {
    expect(pickOrganization(visible, "nope")).toBeUndefined();
  });
});
