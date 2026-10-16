import { describe, expect, it } from "vitest";
import type { Grant, Session } from "@/domain/access";
import {
  NO_BATCH,
  countActions,
  isCounted,
  previewVariance,
  realBatchId,
  toCountRow,
  varianceSummary,
  type StockCount,
} from "./mappers";

const ORG = "org-1";
const SHOP = "shop";
const line = (over: Partial<StockCount["lines"][number]> = {}): StockCount["lines"][number] => ({
  id: "l1",
  lineNo: 1,
  productId: "p",
  productCode: "MILK",
  productName: "Milk",
  batchId: null as never,
  countedQuantity: null,
  unitCost: null,
  reason: null,
  expectedQuantity: "10.000000",
  variance: null,
  varianceValue: null,
  ...over,
});
const count = (over: Partial<StockCount> = {}): StockCount => ({
  id: "c-1",
  organizationId: ORG,
  countNo: "CNT-1",
  location: { id: SHOP, code: "GUL", name: "Gulshan shop" },
  orgUnitId: null,
  status: "DRAFT",
  occurredAt: "2026-10-16T08:00:00Z",
  memo: null,
  postedAt: null,
  postedBy: null,
  bookQuantityVisible: true,
  version: 1,
  lineCount: 1,
  lines: [line()],
  ...over,
});
const session = (grants: Grant[], superAdmin = false): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin,
  organization: { id: ORG, code: "D", name: "D", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  structure: null,
});
const at = (permission: string, scopeId = SHOP): Grant => ({ permission, scopeType: "LOCATION", scopeId });

describe("who may do what with a count (guide: COUNT fills in, posting also needs ADJUST)", () => {
  it("a counter may fill in and cancel an open count but not post it (blind sheet)", () => {
    expect(countActions(session([at("INVENTORY.COUNT")]), ORG, count())).toEqual({
      edit: true,
      cancel: true,
      post: false,
    });
  });

  it("COUNT plus ADJUST at the place may also post", () => {
    expect(countActions(session([at("INVENTORY.COUNT"), at("INVENTORY.ADJUST")]), ORG, count())).toEqual({
      edit: true,
      cancel: true,
      post: true,
    });
  });

  it("adjusting alone does not count; reading alone does not count", () => {
    expect(countActions(session([at("INVENTORY.ADJUST"), at("INVENTORY.READ")]), ORG, count())).toEqual({
      edit: false,
      cancel: false,
      post: false,
    });
  });

  it("the right at another place gives nothing here (the tree is known)", () => {
    const other = session([at("INVENTORY.COUNT", "elsewhere"), at("INVENTORY.ADJUST", "elsewhere")]);
    other.structure = {
      organizationId: ORG,
      locations: new Map([
        [SHOP, { parentLocationId: null, effectiveOrgUnitId: null }],
        ["elsewhere", { parentLocationId: null, effectiveOrgUnitId: null }],
      ]),
      orgUnits: new Map(),
    };
    expect(countActions(other, ORG, count())).toEqual({ edit: false, cancel: false, post: false });
  });

  it("a posted or cancelled count offers nothing, to anyone", () => {
    for (const status of ["POSTED", "CANCELLED"] as const) {
      expect(countActions(session([], true), ORG, count({ status }))).toEqual({
        edit: false,
        cancel: false,
        post: false,
      });
    }
  });
});

describe("the 'no batch' marker", () => {
  it("is not a batch: a product that is not batch-tracked comes back with the backend's nil marker", () => {
    expect(realBatchId(NO_BATCH)).toBeNull();
    expect(realBatchId(null)).toBeNull();
    expect(realBatchId("0194a1b2-0000-7000-8000-000000000001")).toBe("0194a1b2-0000-7000-8000-000000000001");
  });
});

describe("counted, not counted, and zero", () => {
  it("a blank is not counted; zero is counted — none found", () => {
    expect(isCounted(line({ countedQuantity: null }))).toBe(false);
    expect(isCounted(line({ countedQuantity: "0.000000" }))).toBe(true);
  });

  it("the live difference is counted minus what the books held, exact — and unknown when either side is", () => {
    expect(previewVariance("10.000000", "7.5")).toBe("-2.500000");
    expect(previewVariance("10.000000", "12")).toBe("2.000000");
    expect(previewVariance("10.000000", "0")).toBe("-10.000000");
    expect(previewVariance("10.000000", "")).toBeNull(); // not counted
    expect(previewVariance(null, "5")).toBeNull(); // blind
    expect(previewVariance("10.000000", "abc")).toBeNull();
  });
});

describe("what a count found", () => {
  it("sums shortage and overage with their value; uncounted lines add nothing", () => {
    const found = varianceSummary(
      count({
        lines: [
          line({ id: "1", countedQuantity: "7", variance: "-3.000000", varianceValue: "-120.0000" }),
          line({ id: "2", countedQuantity: "13", variance: "2.000000", varianceValue: "80.0000" }),
          line({ id: "3", countedQuantity: "4", variance: "-1.000000", varianceValue: "-10.0000" }),
          line({ id: "4" }),
        ],
      }),
    );
    expect(found).toEqual({
      short: "4.000000",
      over: "2.000000",
      shortValue: "130.0000",
      overValue: "80.0000",
    });
  });

  it("a blind count has no figures to sum", () => {
    expect(varianceSummary(count({ bookQuantityVisible: false }))).toBeNull();
  });

  it("a row carries the place and the line count", () => {
    expect(toCountRow(count())).toMatchObject({ countNo: "CNT-1", lineCount: 1, location: { code: "GUL" } });
  });
});
