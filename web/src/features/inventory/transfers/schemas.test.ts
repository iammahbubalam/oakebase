import { describe, expect, it } from "vitest";
import {
  dispatchFormSchema,
  openTransferFormDefaults,
  openTransferFormSchema,
  receiveFormSchema,
  toDispatchRequest,
  toMoveNowRequest,
  toOpenTransferRequest,
  toReceiveRequest,
  type OpenTransferFormValues,
} from "./schemas";

const open = (over: Partial<OpenTransferFormValues> = {}): OpenTransferFormValues => ({
  ...openTransferFormDefaults("Asia/Dhaka", { mode: "SEND", fromLocationId: "dc", toLocationId: "shop" }),
  occurredAt: "2026-10-16T14:00",
  lines: [{ productId: "p-1", quantity: "8" }],
  ...over,
});
const issue = (values: OpenTransferFormValues, path: string) =>
  openTransferFormSchema.safeParse(values).error?.issues.find((i) => i.path.join(".") === path)?.message;

describe("a new transfer", () => {
  it("needs two different places and a product with a quantity", () => {
    expect(openTransferFormSchema.safeParse(open()).success).toBe(true);
    expect(issue(open({ toLocationId: "dc" }), "toLocationId")).toBe("Choose two different places.");
    expect(issue(open({ fromLocationId: "" }), "fromLocationId")).toBe("Choose where the stock comes from.");
    expect(issue(open({ lines: [{ productId: "", quantity: "1" }] }), "lines.0.productId")).toBe(
      "Choose a product.",
    );
    expect(issue(open({ lines: [{ productId: "p", quantity: "0" }] }), "lines.0.quantity")).toMatch(
      /above zero/,
    );
    expect(issue(open({ lines: [] }), "lines")).toBe("Add at least one product.");
  });

  it("moving now takes one product; sending takes several", () => {
    const two = [
      { productId: "p-1", quantity: "1" },
      { productId: "p-2", quantity: "2" },
    ];
    expect(issue(open({ mode: "MOVE", lines: two }), "lines")).toMatch(/one product/);
    expect(openTransferFormSchema.safeParse(open({ mode: "SEND", lines: two })).success).toBe(true);
    expect(openTransferFormSchema.safeParse(open({ mode: "MOVE" })).success).toBe(true);
  });

  it("the request carries the mode (asking or sending), full-scale quantities and the zone's instant", () => {
    const request = toOpenTransferRequest(open({ mode: "REQUEST" }), "Asia/Dhaka");
    expect(request).toMatchObject({
      mode: "REQUEST",
      fromLocationId: "dc",
      toLocationId: "shop",
      occurredAt: "2026-10-16T08:00:00.000Z",
    });
    expect(request.lines).toEqual([{ productId: "p-1", batchId: undefined, quantity: "8.000000" }]);
    expect(toOpenTransferRequest(open({ mode: "SEND" }), "Asia/Dhaka").mode).toBe("SEND");
  });

  it("an instant move is one call with one product — never the transfer-document request", () => {
    expect(toMoveNowRequest(open({ mode: "MOVE" }), "Asia/Dhaka")).toEqual({
      productId: "p-1",
      batchId: undefined,
      quantity: "8.000000",
      fromLocationId: "dc",
      toLocationId: "shop",
      occurredAt: "2026-10-16T08:00:00.000Z",
    });
  });
});

describe("sending what was asked for", () => {
  const schema = dispatchFormSchema(["10.000000", "4.000000"]);
  const values = (a: string, b: string) => ({
    occurredAt: "2026-10-16T14:00",
    lines: [
      { lineNo: 1, quantity: a, batchId: "" },
      { lineNo: 2, quantity: b, batchId: "" },
    ],
  });

  it("may send less than asked, or none of one line, but not more, and not nothing at all", () => {
    expect(schema.safeParse(values("6", "")).success).toBe(true);
    expect(schema.safeParse(values("11", "")).error?.issues[0]?.message).toBe("Only 10 was asked for.");
    expect(schema.safeParse(values("", "0")).error?.issues[0]?.message).toBe("Send at least one line.");
  });

  it("the request leaves out the lines sent at zero", () => {
    const request = toDispatchRequest(values("6", "0"), "Asia/Dhaka");
    expect(request.lines).toEqual([{ lineNo: 1, batchId: undefined, quantity: "6.000000" }]);
  });
});

describe("counting what arrived", () => {
  const schema = receiveFormSchema(["6.000000"]);
  const values = (q: string) => ({ occurredAt: "2026-10-16T14:00", lines: [{ lineNo: 1, quantity: q }] });

  it("any amount from none up to what was sent — the rest is lost in transit — but never more", () => {
    expect(schema.safeParse(values("6")).success).toBe(true);
    expect(schema.safeParse(values("0")).success).toBe(true);
    expect(schema.safeParse(values("4.5")).success).toBe(true);
    expect(schema.safeParse(values("7")).error?.issues[0]?.message).toBe("Only 6 was sent.");
    expect(schema.safeParse(values("")).error?.issues[0]?.message).toBe("Enter what arrived (0 if nothing).");
  });

  it("counts every line it was given, at full scale", () => {
    expect(toReceiveRequest(values("4.5"), "Asia/Dhaka").lines).toEqual([
      { lineNo: 1, quantity: "4.500000" },
    ]);
  });
});
