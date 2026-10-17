import { afterEach, describe, expect, it, vi } from "vitest";
import { loadPlaceChoices } from "./loaders";

const GET = vi.fn();
vi.mock("@/data/api/server", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { serverApi: { GET: (...a: unknown[]) => GET(...a) }, unwrap: dataOrThrow };
});
const structure = vi.fn();
vi.mock("@/data/session/structure", () => ({ loadStructureViews: (...a: unknown[]) => structure(...a) }));

const view = (id: string, name: string, capabilities: string[]) => ({
  id,
  organizationId: "o",
  parentLocationId: null,
  usage: "INTERNAL",
  locationTypeId: "t",
  typeCode: "STORE",
  operatedByOrgUnitId: null,
  effectiveOrgUnitId: null,
  code: id.toUpperCase(),
  name,
  address: {},
  phone: null,
  email: null,
  capabilities,
  status: "ACTIVE",
  version: 0,
});
const rule = {
  capability: "SELL",
  notSetUp: "isn't set up to sell",
  permitted: (id: string) => id !== "secret",
} as const;
const ok = (data: unknown) => ({ data, response: new Response(null, { status: 200 }) });

describe("loadPlaceChoices", () => {
  afterEach(() => vi.clearAllMocks());

  it("with the structure: permitted and able are plain, permitted but unable are disabled with the reason, not permitted are absent", async () => {
    structure.mockResolvedValue({
      locations: [
        view("shop", "Shop", ["SELL"]),
        view("depot", "Depot", ["HOLD_STOCK"]),
        view("secret", "Secret", ["SELL"]),
      ],
      orgUnits: [],
    });
    expect(await loadPlaceChoices("o", rule)).toEqual([
      { id: "depot", label: "Depot (DEPOT)", depth: 0, disabledReason: "isn't set up to sell" },
      { id: "shop", label: "Shop (SHOP)", depth: 0 },
    ]);
    expect(GET).not.toHaveBeenCalled();
  });

  it("when no place can be read (organization-wide grants only, B-008), the stock picker's places stand in — only those the person may use", async () => {
    structure.mockRejectedValue(new Error("403"));
    GET.mockResolvedValue(
      ok([
        { id: "shop", code: "SHOP", name: "Shop", typeCode: null },
        { id: "secret", code: "SEC", name: "Secret", typeCode: null },
      ]),
    );
    expect(await loadPlaceChoices("o", rule)).toEqual([{ id: "shop", label: "Shop (SHOP)" }]);
  });

  it("when neither can be read there are simply no places, not a crash", async () => {
    structure.mockRejectedValue(new Error("403"));
    GET.mockResolvedValue({
      error: { code: "COMMON.FORBIDDEN" },
      response: new Response(null, { status: 403 }),
    });
    expect(await loadPlaceChoices("o", rule)).toEqual([]);
  });
});
