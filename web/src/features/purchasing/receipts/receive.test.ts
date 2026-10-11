import { describe, expect, it } from "vitest";
import { remainingQuantity, toReceivableLines, type ReceivableLine } from "./mappers";
import {
  receiveFormDefaults,
  receiveFormSchema,
  receiveFormTotal,
  toReceiveGoodsRequest,
  type ReceiveFormValues,
} from "./schemas";
import type { PurchaseOrder } from "../orders/mappers";

type PoLine = PurchaseOrder["lines"][number];
const poLine = (over: Partial<PoLine>): PoLine =>
  ({
    id: "l-1",
    productId: "p-1",
    productCode: "MILK",
    productName: "Milk",
    uomId: "u-1",
    uomCode: "L",
    orderedQuantity: "10.000000",
    receivedQuantity: "0.000000",
    unitCost: "50.0000",
    ...over,
  }) as PoLine;
const order = (...lines: PoLine[]) => ({ lines }) as unknown as PurchaseOrder;

const row = (over: Partial<ReceivableLine> = {}): ReceivableLine => ({
  id: "l-1",
  productId: "p-1",
  productCode: "MILK",
  productName: "Milk",
  uomId: "u-1",
  uomCode: "L",
  ordered: "10.000000",
  received: "0.000000",
  remaining: "10.000000",
  unitCost: "50.0000",
  batchTracked: false,
  ...over,
});

describe("open lines of an order", () => {
  it("remaining is exact (0.3 − 0.1 is not 0.19999999999999998)", () => {
    expect(remainingQuantity(poLine({ orderedQuantity: "0.300000", receivedQuantity: "0.100000" }))).toBe(
      "0.200000",
    );
  });

  it("a fully received line is left out; the rest keep their order", () => {
    const lines = toReceivableLines(
      order(
        poLine({ id: "a", orderedQuantity: "5.000000", receivedQuantity: "5.000000" }),
        poLine({ id: "b", orderedQuantity: "5.000000", receivedQuantity: "2.000000" }),
        poLine({ id: "c", productId: "p-tracked" }),
      ),
      (id) => id === "p-tracked",
      () => undefined,
    );
    expect(lines.map((l) => l.id)).toEqual(["b", "c"]);
    expect(lines[0]!.remaining).toBe("3.000000");
    expect(lines.map((l) => l.batchTracked)).toEqual([false, true]);
  });
});

describe("a line ordered by the carton", () => {
  it("is received in the product's base unit: the form shows and sends the base unit, never the carton", () => {
    // 10 cartons of 12 = 120 pieces; the backend keeps the order line in pieces and `uomId` is the carton.
    const carton = poLine({
      id: "ctn",
      productId: "p-soda",
      uomId: "u-carton",
      uomCode: "CTN",
      orderedQuantity: "120.000000",
      receivedQuantity: "0.000000",
      unitCost: "8.3333",
    });
    const [line] = toReceivableLines(
      order(carton),
      () => false,
      (id) => (id === "p-soda" ? { uomId: "u-piece", code: "pcs" } : undefined),
    );
    expect(line).toMatchObject({
      uomId: "u-piece",
      uomCode: "pcs",
      remaining: "120.000000",
      unitCost: "8.3333",
    });
    const request = toReceiveGoodsRequest(receiveFormDefaults([line!], "wh-1", "UTC"), "po-1", "UTC", [
      line!,
    ]);
    expect(request.lines[0]).toMatchObject({ uomId: "u-piece", quantity: "120.000000", unitCost: "8.3333" });
  });

  it("falls back to the line's own unit only when the base unit cannot be read", () => {
    const [line] = toReceivableLines(
      order(poLine({ uomId: "u-x", uomCode: "X" })),
      () => false,
      () => undefined,
    );
    expect(line).toMatchObject({ uomId: "u-x", uomCode: "X" });
  });
});

describe("receive form", () => {
  const schema = receiveFormSchema(["10.000000", "2.500000"]);
  const valid = (over: Partial<ReceiveFormValues> = {}): ReceiveFormValues => ({
    ...receiveFormDefaults([row(), row({ id: "l-2", remaining: "2.500000" })], "wh-1", "Asia/Dhaka"),
    ...over,
  });

  it("is pre-filled with everything still open, at the order's cost", () => {
    const defaults = receiveFormDefaults([row({ remaining: "7.500000" })], "wh-1", "Asia/Dhaka");
    expect(defaults.lines[0]).toMatchObject({ quantity: "7.5", unitCost: "50", purchaseOrderLineId: "l-1" });
    expect(defaults.warehouseId).toBe("wh-1");
  });

  it("accepts exactly what is open", () => {
    expect(schema.safeParse(valid()).success).toBe(true);
  });

  it("refuses more than is open, on that row", () => {
    const values = valid();
    values.lines[1] = { ...values.lines[1]!, quantity: "2.500001" };
    const result = schema.safeParse(values);
    expect(result.success).toBe(false);
    const issue = result.error!.issues.find((i) => i.path.join(".") === "lines.1.quantity");
    expect(issue?.message).toBe("Only 2.5 still to receive.");
  });

  it("needs at least one row to receive something", () => {
    const values = valid();
    values.lines = values.lines.map((l) => ({ ...l, quantity: "" }));
    const result = schema.safeParse(values);
    expect(result.success).toBe(false);
    expect(result.error!.issues.some((i) => i.path.join(".") === "lines")).toBe(true);
  });

  it("a row left empty or 0 is simply not received", () => {
    const values = valid();
    values.lines[1] = { ...values.lines[1]!, quantity: "0" };
    expect(schema.safeParse(values).success).toBe(true);
  });

  it("requires a warehouse and a valid cost", () => {
    expect(schema.safeParse(valid({ warehouseId: "" })).success).toBe(false);
    const values = valid();
    values.lines[0] = { ...values.lines[0]!, unitCost: "abc" };
    expect(schema.safeParse(values).success).toBe(false);
  });

  it("the request carries only rows that receive something, at the backend's scale, with the zone's instant", () => {
    const rows = [row(), row({ id: "l-2", uomId: "u-2", batchTracked: true })];
    const values = valid({ occurredAt: "2026-10-10T13:36" });
    values.lines[0] = { ...values.lines[0]!, quantity: "4", unitCost: "50.5" };
    values.lines[1] = { ...values.lines[1]!, quantity: "2", batchNo: " B-7 ", expiresOn: "2026-12-31" };
    const request = toReceiveGoodsRequest(values, "po-1", "Asia/Dhaka", rows);
    expect(request.occurredAt).toBe("2026-10-10T07:36:00.000Z");
    expect(request.lines).toEqual([
      {
        purchaseOrderLineId: "l-1",
        uomId: "u-1",
        quantity: "4.000000",
        unitCost: "50.5000",
        batchNo: undefined,
        manufacturedOn: undefined,
        expiresOn: undefined,
      },
      {
        purchaseOrderLineId: "l-2",
        uomId: "u-2",
        quantity: "2.000000",
        unitCost: "50.0000",
        batchNo: "B-7",
        manufacturedOn: undefined,
        expiresOn: "2026-12-31",
      },
    ]);

    values.lines[1] = { ...values.lines[1]!, quantity: "" };
    expect(toReceiveGoodsRequest(values, "po-1", "Asia/Dhaka", rows).lines).toHaveLength(1);
  });

  it("batch details are never sent for a product that is not batch-tracked", () => {
    const values = valid();
    values.lines[0] = { ...values.lines[0]!, batchNo: "X-1", expiresOn: "2027-01-01" };
    const sent = toReceiveGoodsRequest(values, "po-1", "UTC", [row(), row()]).lines[0]!;
    expect(sent.batchNo).toBeUndefined();
    expect(sent.expiresOn).toBeUndefined();
  });

  it("the total under the table is exact and only counts rows that receive", () => {
    const values = valid();
    values.lines[0] = { ...values.lines[0]!, quantity: "3", unitCost: "0.1" };
    values.lines[1] = { ...values.lines[1]!, quantity: "" };
    expect(receiveFormTotal(values.lines)).toBe("0.3000");
  });
});
