import { afterEach, describe, expect, it, vi } from "vitest";
import { access, type Session } from "@/domain/access";
import { buildStructure, needsStructure, withStructure } from "./structure";

const GET = vi.fn();
vi.mock("@/data/api/server", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { serverApi: { GET: (...args: unknown[]) => GET(...args) }, unwrap: dataOrThrow };
});

const ok = (data: unknown) => ({ data, response: new Response(null, { status: 200 }) });
const base: Session = {
  userId: "u",
  displayName: "U",
  superAdmin: false,
  organization: null,
  grants: [],
  structure: null,
};
const locationGrant = { permission: "SALES.SELL", scopeType: "LOCATION", scopeId: "l1" } as const;
const orgGrant = { permission: "SALES.SELL", scopeType: "ORGANIZATION", scopeId: "o1" } as const;

describe("when the tree is needed", () => {
  it("not for a super admin or for organization-wide grants only", () => {
    expect(needsStructure({ ...base, superAdmin: true, grants: [] })).toBe(false);
    expect(needsStructure({ ...base, grants: [orgGrant] })).toBe(false);
    expect(needsStructure({ ...base, grants: [] })).toBe(false);
  });
  it("yes as soon as one grant is at an org unit or a location", () => {
    expect(needsStructure({ ...base, grants: [orgGrant, locationGrant] })).toBe(true);
  });
});

describe("buildStructure", () => {
  it("keeps only the edges the check walks", () => {
    const s = buildStructure("o1", {
      locations: [{ id: "l1", parentLocationId: null, effectiveOrgUnitId: "u1", code: "A" } as never],
      orgUnits: [{ id: "u1", parentOrgUnitId: null, name: "Region" } as never],
    });
    expect(s.locations.get("l1")).toEqual({ parentLocationId: null, effectiveOrgUnitId: "u1" });
    expect(s.orgUnits.get("u1")).toEqual({ parentOrgUnitId: null });
    expect(s.organizationId).toBe("o1");
  });
});

describe("withStructure", () => {
  afterEach(() => GET.mockReset());

  it("fetches nothing for a person who does not need it", async () => {
    const session = { ...base, grants: [orgGrant] };
    expect(await withStructure(session, "o1")).toBe(session);
    expect(GET).not.toHaveBeenCalled();
  });

  it("attaches the tree for a location-only person", async () => {
    GET.mockResolvedValueOnce(
      ok([{ id: "l1", parentLocationId: null, effectiveOrgUnitId: null }]),
    ).mockResolvedValueOnce(ok([]));
    const result = await withStructure({ ...base, grants: [locationGrant] }, "o1");
    expect(result.structure?.locations.has("l1")).toBe(true);
  });

  it("a list that is refused (403) is empty, the other still loads: a shop manager reads places but not org units", async () => {
    GET.mockResolvedValueOnce(
      ok([{ id: "l1", parentLocationId: null, effectiveOrgUnitId: "u1" }]),
    ).mockResolvedValueOnce({
      error: { code: "COMMON.FORBIDDEN" },
      response: new Response(null, { status: 403 }),
    });
    const result = await withStructure({ ...base, grants: [locationGrant] }, "o1");
    expect(result.structure?.locations.has("l1")).toBe(true);
    expect(result.structure?.orgUnits.size).toBe(0);
    // The place's unit is known but the unit's own chain is not: a check that needs it is "unknown", not a wrong "no".
    expect(access(result, "SALES.SELL" as never, { type: "LOCATION", id: "l1", organizationId: "o1" })).toBe(
      "yes",
    );
  });

  it("when neither list can be read the check says 'unknown' and the server decides", async () => {
    GET.mockResolvedValue({
      error: { code: "COMMON.FORBIDDEN" },
      response: new Response(null, { status: 403 }),
    });
    const result = await withStructure({ ...base, grants: [locationGrant] }, "o1");
    expect(access(result, "SALES.SELL" as never, { type: "LOCATION", id: "l9", organizationId: "o1" })).toBe(
      "unknown",
    );
  });

  it("any other failure is a failure, not an empty tree", async () => {
    GET.mockResolvedValue({
      error: { code: "COMMON.UNEXPECTED" },
      response: new Response(null, { status: 500 }),
    });
    const result = await withStructure({ ...base, grants: [locationGrant] }, "o1");
    expect(result.structure).toBeNull(); // degraded to unknown by withStructure's catch
  });
});
