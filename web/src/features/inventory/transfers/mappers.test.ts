import { describe, expect, it } from "vitest";
import type { Grant, Session } from "@/domain/access";
import {
  dispatchedLines,
  hasShortage,
  placeLabel,
  toTransferRow,
  transferActions,
  type StockTransfer,
} from "./mappers";

const ORG = "org-1";
const SHOP = "shop"; // asks
const DC = "dc"; // sends
const line = (over: Partial<StockTransfer["lines"][number]> = {}): StockTransfer["lines"][number] => ({
  lineNo: 1,
  productId: "p",
  productCode: "MILK",
  productName: "Milk",
  batchId: null,
  requestedQuantity: "10.000000",
  dispatchedQuantity: null,
  receivedQuantity: null,
  shortageQuantity: "0.000000",
  unitCost: null,
  ...over,
});
const transfer = (over: Partial<StockTransfer> = {}): StockTransfer => ({
  id: "t-1",
  organizationId: ORG,
  transferNo: "TRF-1",
  status: "REQUESTED",
  from: { id: DC, code: "DC", name: "Dhaka centre" },
  to: { id: SHOP, code: "GUL", name: "Gulshan shop" },
  initiatedBy: "u",
  occurredAt: "2026-10-16T08:00:00Z",
  dispatchedAt: null,
  dispatchedBy: null,
  receivedAt: null,
  receivedBy: null,
  memo: null,
  createdAt: "2026-10-16T08:00:00Z",
  version: 0,
  lines: [line()],
  ...over,
});
const session = (grants: Grant[], superAdmin = false): Session => ({
  userId: "u",
  displayName: "U",
  superAdmin,
  organization: { id: ORG, code: "D", name: "D", timezone: "Asia/Dhaka", baseCurrency: "BDT" },
  grants,
  // Two top-level places: the tree is known, so a grant at one cannot be mistaken for a grant at the other.
  structure: {
    organizationId: ORG,
    locations: new Map([
      [SHOP, { parentLocationId: null, effectiveOrgUnitId: null }],
      [DC, { parentLocationId: null, effectiveOrgUnitId: null }],
    ]),
    orgUnits: new Map(),
  },
});
const g = (permission: string, scopeId: string): Grant => ({ permission, scopeType: "LOCATION", scopeId });

const shopManager = session([g("INVENTORY.TRANSFER_REQUEST", SHOP), g("INVENTORY.TRANSFER_RECEIVE", SHOP)]);
const dcManager = session([g("INVENTORY.TRANSFER_DISPATCH", DC)]);

describe("what each end of a transfer may do (guide §4)", () => {
  it("a request: the sending end may send or refuse it; the asking end may withdraw it — nobody else", () => {
    const t = transfer();
    expect(transferActions(dcManager, ORG, t)).toEqual({
      dispatch: true,
      reject: true,
      cancel: false,
      receive: false,
    });
    expect(transferActions(shopManager, ORG, t)).toEqual({
      dispatch: false,
      reject: false,
      cancel: true,
      receive: false,
    });
  });

  it("a shipment on the way: only the receiving end confirms it, and nothing can be refused or withdrawn any more", () => {
    const t = transfer({ status: "DISPATCHED" });
    expect(transferActions(shopManager, ORG, t)).toEqual({
      dispatch: false,
      reject: false,
      cancel: false,
      receive: true,
    });
    expect(transferActions(dcManager, ORG, t)).toEqual({
      dispatch: false,
      reject: false,
      cancel: false,
      receive: false,
    });
  });

  it("a finished transfer offers nothing, to anyone — a super admin included", () => {
    for (const status of ["RECEIVED", "REJECTED", "CANCELLED"] as const) {
      expect(transferActions(session([], true), ORG, transfer({ status }))).toEqual({
        dispatch: false,
        reject: false,
        cancel: false,
        receive: false,
      });
    }
  });

  it("holding the right at the WRONG end gives nothing: the dispatch right at the shop does not let it send the centre's stock", () => {
    const wrongEnd = session([g("INVENTORY.TRANSFER_DISPATCH", SHOP), g("INVENTORY.TRANSFER_REQUEST", DC)]);
    expect(transferActions(wrongEnd, ORG, transfer())).toEqual({
      dispatch: false,
      reject: false,
      cancel: false,
      receive: false,
    });
  });

  it("a super admin may act on the open ends", () => {
    expect(transferActions(session([], true), ORG, transfer()).dispatch).toBe(true);
    expect(transferActions(session([], true), ORG, transfer({ status: "DISPATCHED" })).receive).toBe(true);
  });
});

describe("the rest of the transfer mapper", () => {
  it("labels an end once", () => {
    expect(placeLabel({ name: "Gulshan shop", code: "GUL" })).toBe("Gulshan shop (GUL)");
  });

  it("a short arrival is flagged; a full one is not", () => {
    expect(hasShortage(transfer({ lines: [line({ shortageQuantity: "2.000000" })] }))).toBe(true);
    expect(hasShortage(transfer({ lines: [line()] }))).toBe(false);
  });

  it("only lines that actually left are received", () => {
    const t = transfer({
      status: "DISPATCHED",
      lines: [
        line({ lineNo: 1, dispatchedQuantity: "8.000000" }),
        line({ lineNo: 2, dispatchedQuantity: "0.000000" }),
        line({ lineNo: 3, dispatchedQuantity: null }),
      ],
    });
    expect(dispatchedLines(t).map((l) => l.lineNo)).toEqual([1]);
  });

  it("a row carries both ends and the line count", () => {
    expect(toTransferRow(transfer())).toMatchObject({
      transferNo: "TRF-1",
      lineCount: 1,
      to: { code: "GUL" },
    });
  });
});
