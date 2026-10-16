import { afterEach, describe, expect, it, vi } from "vitest";
import type { Session } from "@/domain/access";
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

  it("degrades to no tree (so the check says 'unknown') when the lists cannot be read", async () => {
    GET.mockResolvedValue({
      error: { code: "COMMON.FORBIDDEN" },
      response: new Response(null, { status: 403 }),
    });
    const result = await withStructure({ ...base, grants: [locationGrant] }, "o1");
    expect(result.structure).toBeNull();
  });
});
