import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import { describeAction, toAuditRow } from "./mappers";
import { AUDIT_FILTERS } from "./schemas";

describe("describeAction", () => {
  it("turns a constant into words, dropping the module", () => {
    expect(describeAction("CATALOG.PRODUCT_CREATED")).toBe("Product created");
    expect(describeAction("IDENTITY.USER_PASSWORD_CHANGED")).toBe("User password changed");
  });

  it("an action without a module is just made readable", () => {
    expect(describeAction("LOGIN_FAILED")).toBe("Login failed");
    expect(describeAction("")).toBe("");
  });
});

describe("toAuditRow", () => {
  it("keeps what the list shows", () => {
    const row = toAuditRow({
      id: "a-1",
      occurredAt: "2026-10-01T10:00:00Z",
      actorId: null,
      action: "X.Y",
      entityType: "Product",
      entityId: "p-1",
      branchId: "b-1",
      correlationId: "c-1",
      reason: null,
    });
    expect(row).toEqual({
      id: "a-1",
      occurredAt: "2026-10-01T10:00:00Z",
      actorId: null,
      action: "X.Y",
      entityType: "Product",
      entityId: "p-1",
      correlationId: "c-1",
      reason: null,
    });
  });
});

describe("audit URL filters", () => {
  it("keeps real ids and a type; garbage ids read as unfiltered", () => {
    const id = "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d";
    expect(parseSearchParams(AUDIT_FILTERS, { actorId: id, entityType: " Product ", entityId: id })).toEqual({
      actorId: id,
      entityType: "Product",
      entityId: id,
    });
    expect(parseSearchParams(AUDIT_FILTERS, { actorId: "x", entityId: "y", entityType: "" })).toEqual({
      actorId: undefined,
      entityType: undefined,
      entityId: undefined,
    });
  });
});
