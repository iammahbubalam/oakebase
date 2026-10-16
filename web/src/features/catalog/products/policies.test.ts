import { describe, expect, it } from "vitest";
import type { Session } from "@/domain/access";
import { canManageProducts } from "./policies";

const session = (grants: Session["grants"], superAdmin = false): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin,
  organization: { id: "o1", code: "DEMO", name: "Demo", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  structure: null,
});

describe("canManageProducts", () => {
  it("needs CATALOG.PRODUCT_MANAGE at the organization", () => {
    expect(
      canManageProducts(
        session([{ permission: "CATALOG.PRODUCT_MANAGE", scopeType: "ORGANIZATION", scopeId: "o1" }]),
        "o1",
      ),
    ).toBe(true);
  });

  it("read-only users and other organizations' managers may not", () => {
    expect(
      canManageProducts(
        session([{ permission: "CATALOG.PRODUCT_READ", scopeType: "ORGANIZATION", scopeId: "o1" }]),
        "o1",
      ),
    ).toBe(false);
    expect(
      canManageProducts(
        session([{ permission: "CATALOG.PRODUCT_MANAGE", scopeType: "ORGANIZATION", scopeId: "o2" }]),
        "o1",
      ),
    ).toBe(false);
  });

  it("super admin may", () => {
    expect(canManageProducts(session([], true), "o1")).toBe(true);
  });
});
