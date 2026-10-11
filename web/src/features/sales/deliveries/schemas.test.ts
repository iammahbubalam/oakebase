import { describe, expect, it } from "vitest";
import { parseSearchParams } from "@/lib/url/search-params";
import type { DeliverableLine } from "./mappers";
import {
  DELIVERY_FILTERS,
  deliverFormDefaults,
  deliverFormSchema,
  deliveryValue,
  toRecordDeliveryRequest,
  type DeliverFormValues,
} from "./schemas";

const row = (over: Partial<DeliverableLine> = {}): DeliverableLine => ({
  id: "l-1",
  productCode: "MILK",
  productName: "Milk",
  uomCode: "L",
  ordered: "10.000000",
  delivered: "4.000000",
  remaining: "6.000000",
  unitPrice: "70.0000",
  ...over,
});
const rows = [row(), row({ id: "l-2", remaining: "2.500000", unitPrice: "0.1000" })];
const schema = deliverFormSchema(rows.map((r) => r.remaining));
const valid = (): DeliverFormValues => deliverFormDefaults(rows, "Asia/Dhaka");
const issue = (values: DeliverFormValues, path: string) =>
  schema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("deliver form", () => {
  it("is pre-filled with everything still open", () => {
    expect(valid().lines).toEqual([
      { salesOrderLineId: "l-1", quantity: "6" },
      { salesOrderLineId: "l-2", quantity: "2.5" },
    ]);
    expect(schema.safeParse(valid()).success).toBe(true);
  });

  it("refuses more than is open, on that row", () => {
    const values = valid();
    values.lines[1] = { ...values.lines[1]!, quantity: "2.500001" };
    expect(issue(values, "lines.1.quantity")).toBe("Only 2.5 still to deliver.");
  });

  it("a row left empty or 0 is not delivered; delivering nothing at all is refused", () => {
    const some = valid();
    some.lines[1] = { ...some.lines[1]!, quantity: "0" };
    expect(schema.safeParse(some).success).toBe(true);
    const none = valid();
    none.lines = none.lines.map((l) => ({ ...l, quantity: "" }));
    expect(issue(none, "lines")).toBe("Enter a quantity for at least one line.");
  });

  it("the request carries only delivered rows, at full scale, with the zone's instant", () => {
    const values = { ...valid(), occurredAt: "2026-10-10T13:36", memo: " truck 7 " };
    values.lines[1] = { ...values.lines[1]!, quantity: "" };
    const request = toRecordDeliveryRequest(values, "so-1", "Asia/Dhaka");
    expect(request).toEqual({
      salesOrderId: "so-1",
      occurredAt: "2026-10-10T07:36:00.000Z",
      memo: "truck 7",
      lines: [{ salesOrderLineId: "l-1", quantity: "6.000000" }],
    });
  });

  it("the value delivered is exact and counts only delivered, priced rows", () => {
    const values = valid();
    values.lines[0] = { ...values.lines[0]!, quantity: "3" };
    values.lines[1] = { ...values.lines[1]!, quantity: "2.5" };
    expect(deliveryValue(values.lines, rows)).toBe("210.2500"); // 3 × 70 + 2.5 × 0.1
    values.lines[0] = { ...values.lines[0]!, quantity: "" };
    expect(deliveryValue(values.lines, rows)).toBe("0.2500");
  });
});

describe("deliveries URL filters", () => {
  it("accept the backend's filters and nothing else; malformed reads as not set", () => {
    expect(
      parseSearchParams(DELIVERY_FILTERS, {
        salesOrderId: "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d",
        from: "2026-10-01",
        other: "x",
      }),
    ).toEqual({
      salesOrderId: "01a12776-3b0f-7c1e-8a2d-4f5e6a7b8c9d",
      from: "2026-10-01",
    });
    expect(parseSearchParams(DELIVERY_FILTERS, {})).toEqual({});
  });
});
