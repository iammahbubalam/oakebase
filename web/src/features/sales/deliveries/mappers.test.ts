import { describe, expect, it } from "vitest";
import { canDeliverStatus } from "../orders/commands";
import { SO_STATUS, type SOStatus, type SalesOrder } from "../orders/mappers";
import {
  remainingToDeliver,
  reversalLinkOf,
  toDeliverableLines,
  toDeliveryRow,
  type Delivery,
} from "./mappers";

type Line = SalesOrder["lines"][number];
const line = (over: Partial<Line>): Line =>
  ({
    id: "l-1",
    productCode: "MILK",
    productName: "Milk",
    uomCode: "L",
    orderedQuantity: "10.000000",
    deliveredQuantity: "0.000000",
    unitPrice: "70.0000",
    ...over,
  }) as Line;

describe("what is still open on an order", () => {
  it("is exact (0.3 − 0.1 is not 0.19999999999999998)", () => {
    expect(remainingToDeliver(line({ orderedQuantity: "0.300000", deliveredQuantity: "0.100000" }))).toBe(
      "0.200000",
    );
  });

  it("a fully delivered line is left out; the rest keep their order and price", () => {
    const order = {
      lines: [
        line({ id: "a", orderedQuantity: "5.000000", deliveredQuantity: "5.000000" }),
        line({ id: "b", orderedQuantity: "5.000000", deliveredQuantity: "2.000000" }),
        line({ id: "c", unitPrice: null }),
      ],
    } as unknown as SalesOrder;
    const lines = toDeliverableLines(order, {});
    expect(lines.map((l) => l.id)).toEqual(["b", "c"]);
    expect(lines[0]!.remaining).toBe("3.000000");
    expect(lines[1]!.unitPrice).toBeNull();
  });
});

describe("a line ordered by the carton", () => {
  it("is delivered in the base unit: the open quantity is labelled with the base unit, not the carton", () => {
    const order = {
      lines: [
        line({
          id: "ctn",
          productId: "p-soda",
          uomCode: "CTN",
          orderedQuantity: "24.000000",
          deliveredQuantity: "0.000000",
        }),
      ],
    } as unknown as SalesOrder;
    expect(toDeliverableLines(order, { "p-soda": "pcs" })[0]).toMatchObject({
      uomCode: "pcs",
      remaining: "24.000000",
    });
    // Unknown base unit: no unit rather than the wrong one.
    expect(toDeliverableLines(order, {})[0]!.uomCode).toBe("");
  });
});

describe("delivery rows", () => {
  it("a reversal is flagged and lines are counted", () => {
    const view = {
      id: "d-1",
      deliveryNo: "DLV-1",
      customerName: "Shop",
      warehouseCode: "WH-A",
      salesOrderId: "so-1",
      occurredAt: "2026-10-10T08:00:00Z",
      reversalOfId: "d-0",
      lines: [{}, {}],
    } as unknown as Delivery;
    expect(toDeliveryRow(view)).toMatchObject({ isReversal: true, itemCount: 2, deliveryNo: "DLV-1" });
    expect(toDeliveryRow({ ...view, reversalOfId: null }).isReversal).toBe(false);
  });
});

describe("which orders can be delivered against", () => {
  it("only confirmed and partly delivered ones", () => {
    const deliverable = (Object.keys(SO_STATUS) as SOStatus[]).filter(canDeliverStatus);
    expect(deliverable).toEqual(["CONFIRMED", "PARTIALLY_DELIVERED"]);
  });
});

describe("a delivery and its reversal", () => {
  const original = { id: "d-1", deliveryNo: "DLV-1", reversalOfId: null };
  const mirror = { id: "d-2", deliveryNo: "DLV-2", reversalOfId: "d-1" };
  const other = { id: "d-3", deliveryNo: "DLV-3", reversalOfId: null };

  it("the original knows it was reversed, and by which delivery", () => {
    expect(reversalLinkOf(original, [original, mirror, other])).toEqual({
      kind: "reversed",
      by: { id: "d-2", deliveryNo: "DLV-2" },
    });
  });

  it("the reversal knows what it reverses", () => {
    expect(reversalLinkOf(mirror, [original, mirror, other])).toEqual({
      kind: "reversal",
      of: { id: "d-1", deliveryNo: "DLV-1" },
    });
  });

  it("an untouched delivery has no link (so Reverse is offered)", () => {
    expect(reversalLinkOf(other, [original, mirror, other])).toEqual({ kind: "none" });
  });
});
