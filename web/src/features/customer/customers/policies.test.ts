import { describe, expect, it } from "vitest";
import type { Grant, Session } from "@/domain/access";
import { canLocateCustomers, canManageCustomers, canReadCustomers } from "./policies";

const ORG = "org-1";
const session = (permissions: string[], superAdmin = false): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin,
  organization: { id: ORG, code: "D", name: "D", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants: permissions.map((permission): Grant => ({ permission, scopeType: "ORGANIZATION", scopeId: ORG })),
  structure: null,
});

describe("who may set the place of a customer's address (core plan 31)", () => {
  it("CUSTOMER.LOCATE alone is enough — a delivery man corrects a pin without editing the customer", () => {
    const deliveryMan = session(["CUSTOMER.READ", "CUSTOMER.LOCATE"]);
    expect(canLocateCustomers(deliveryMan, ORG)).toBe(true);
    expect(canManageCustomers(deliveryMan, ORG)).toBe(false);
  });

  it("CUSTOMER.MANAGE also allows it (a customer manager may pin their own customers)", () => {
    expect(canLocateCustomers(session(["CUSTOMER.READ", "CUSTOMER.MANAGE"]), ORG)).toBe(true);
  });

  it("reading customers is not enough, and a person with nothing cannot", () => {
    expect(canLocateCustomers(session(["CUSTOMER.READ"]), ORG)).toBe(false);
    expect(canReadCustomers(session(["CUSTOMER.READ"]), ORG)).toBe(true);
    expect(canLocateCustomers(session([]), ORG)).toBe(false);
  });

  it("another organization's grant gives nothing here", () => {
    const elsewhere = session([]);
    elsewhere.grants = [{ permission: "CUSTOMER.LOCATE", scopeType: "ORGANIZATION", scopeId: "org-2" }];
    expect(canLocateCustomers(elsewhere, ORG)).toBe(false);
  });
});
