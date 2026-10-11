import { describe, expect, it } from "vitest";
import { Permission } from "@/generated/permissions";
import { can, canAnywhere, type Grant, type Session } from "./access";

const ORG = "org-1";
const OTHER_ORG = "org-2";
const BRANCH = "branch-1";
const WAREHOUSE = "wh-1";
const OTHER_WAREHOUSE = "wh-2";

const session = (grants: Grant[], superAdmin = false): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin,
  organization: { id: ORG, code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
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

const org = { type: "ORGANIZATION", id: ORG } as const;
const branch = { type: "BRANCH", id: BRANCH, organizationId: ORG } as const;
const warehouse = { type: "WAREHOUSE", id: WAREHOUSE, organizationId: ORG } as const;
const otherWarehouse = { type: "WAREHOUSE", id: OTHER_WAREHOUSE, organizationId: ORG } as const;
const foreignWarehouse = { type: "WAREHOUSE", id: "wh-9", organizationId: OTHER_ORG } as const;

describe("can(session, permission, scope) — the backend's hierarchy", () => {
  it.each([
    ["super admin, no grants → everything", session([], true), org, true],
    ["super admin → even another organization", session([], true), foreignWarehouse, true],
    ["org grant → the organization", session([grant("ORGANIZATION", ORG)]), org, true],
    ["org grant → its branches", session([grant("ORGANIZATION", ORG)]), branch, true],
    ["org grant → its warehouses", session([grant("ORGANIZATION", ORG)]), warehouse, true],
    [
      "org grant → not another organization's warehouse",
      session([grant("ORGANIZATION", ORG)]),
      foreignWarehouse,
      false,
    ],
    ["branch grant → that branch", session([grant("BRANCH", BRANCH)]), branch, true],
    ["branch grant → not the organization", session([grant("BRANCH", BRANCH)]), org, false],
    [
      "branch grant → not a warehouse (warehouses hang off the organization)",
      session([grant("BRANCH", BRANCH)]),
      warehouse,
      false,
    ],
    ["warehouse grant → that warehouse", session([grant("WAREHOUSE", WAREHOUSE)]), warehouse, true],
    [
      "warehouse grant → not another warehouse",
      session([grant("WAREHOUSE", WAREHOUSE)]),
      otherWarehouse,
      false,
    ],
    ["warehouse grant → not the organization", session([grant("WAREHOUSE", WAREHOUSE)]), org, false],
    [
      "a warehouse id used as a branch id does not match",
      session([grant("WAREHOUSE", BRANCH)]),
      branch,
      false,
    ],
    ["no grants → nothing", session([]), org, false],
  ])("%s", (_name, s, scope, expected) => {
    expect(can(s, Permission.SALES_SELL, scope)).toBe(expected);
  });

  it("a grant of another permission does not count", () => {
    expect(
      can(session([grant("ORGANIZATION", ORG, Permission.SALES_READ)]), Permission.SALES_SELL, org),
    ).toBe(false);
  });
});

describe("canAnywhere(session, permission, organization) — for menus", () => {
  it("counts an org grant only for that organization", () => {
    const s = session([grant("ORGANIZATION", ORG)]);
    expect(canAnywhere(s, Permission.SALES_SELL, ORG)).toBe(true);
    expect(canAnywhere(s, Permission.SALES_SELL, OTHER_ORG)).toBe(false);
  });

  it("counts a warehouse or branch grant inside the user's own organization", () => {
    expect(canAnywhere(session([grant("WAREHOUSE", WAREHOUSE)]), Permission.SALES_SELL, ORG)).toBe(true);
    expect(canAnywhere(session([grant("BRANCH", BRANCH)]), Permission.SALES_SELL, ORG)).toBe(true);
    expect(canAnywhere(session([grant("WAREHOUSE", WAREHOUSE)]), Permission.SALES_SELL, OTHER_ORG)).toBe(
      false,
    );
  });

  it("super admin sees every menu; no grant sees none", () => {
    expect(canAnywhere(session([], true), Permission.SALES_SELL, OTHER_ORG)).toBe(true);
    expect(canAnywhere(session([]), Permission.SALES_SELL, ORG)).toBe(false);
  });
});

describe("permission codes", () => {
  it("are typed: a typo does not compile", () => {
    // @ts-expect-error — "SALES.SEL" is not a permission the backend knows
    expect(can(session([], true), "SALES.SEL", org)).toBe(true);
  });
});
