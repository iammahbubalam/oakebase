import { describe, expect, it } from "vitest";
import { entryTotal, lineTagLabel, toJournalEntryRow, type JournalEntryView } from "./mappers";
import { SOURCE_TYPE_LABELS, canReverseType, journalSourceHref } from "./source-document";

const entry = {
  id: "e-1",
  entryNo: "JE-000001",
  occurredAt: "2026-10-01T10:00:00Z",
  sourceDocType: "SALES_INVOICE",
  sourceDocId: "inv-1",
  reversalOfId: null,
  memo: null,
  lines: [
    { id: "l1", debit: "700.0000", credit: "0.0000" },
    { id: "l2", debit: "0.0000", credit: "700.0000" },
  ],
} as unknown as JournalEntryView;

describe("journal mappers", () => {
  it("an entry's amount is the sum of its debits; both sides agree", () => {
    expect(toJournalEntryRow(entry).total).toBe("700.0000");
    expect(entryTotal(entry.lines, "credit")).toBe("700.0000");
  });
});

describe("journal source documents", () => {
  it("links each document type to its page", () => {
    expect(journalSourceHref("acme", "SALES_INVOICE", "i-1")).toBe("/acme/sales/invoices/i-1");
    expect(journalSourceHref("acme", "DELIVERY", "d-1")).toBe("/acme/sales/deliveries/d-1");
    expect(journalSourceHref("acme", "RECEIPT", "r-1")).toBe("/acme/sales/receipts/r-1");
    expect(journalSourceHref("acme", "GRN", "g-1")).toBe("/acme/purchasing/receipts/g-1");
    expect(journalSourceHref("acme", "SUPPLIER_INVOICE", "s-1")).toBe("/acme/purchasing/invoices/s-1");
    expect(journalSourceHref("acme", "DIRECT_PURCHASE", "p-1")).toBe("/acme/purchasing/direct/p-1");
    expect(journalSourceHref("acme", "PAYMENT", "y-1")).toBe("/acme/purchasing/payments/y-1");
  });

  it("manual entries, reversals and entries without a document have no link", () => {
    expect(journalSourceHref("acme", "MANUAL", "x")).toBeNull();
    expect(journalSourceHref("acme", "REVERSAL", "x")).toBeNull();
    expect(journalSourceHref("acme", "SALES_INVOICE", null)).toBeNull();
  });

  it("only what a person posted can be reversed from the journal (a document is reversed from its own page)", () => {
    expect(canReverseType("MANUAL")).toBe(true);
    expect(canReverseType("OPENING_BALANCE")).toBe(true);
    for (const type of ["SALES_INVOICE", "DELIVERY", "REVERSAL", "GRN"])
      expect(canReverseType(type)).toBe(false);
  });
});

describe("line tags", () => {
  const names = { places: { l1: "Gulshan shop" }, orgUnits: { u1: "North" } };
  it("read as place · org unit, by name, with a dash when untagged or unreadable", () => {
    expect(lineTagLabel({ locationId: "l1", orgUnitId: "u1" }, names)).toBe("Gulshan shop · North");
    expect(lineTagLabel({ locationId: null, orgUnitId: "u1" }, names)).toBe("North");
    expect(lineTagLabel({ locationId: null, orgUnitId: null }, names)).toBe("—");
    expect(lineTagLabel({ locationId: "gone", orgUnitId: "gone" }, names)).toBe("—");
  });
});

describe("entry sources", () => {
  it("names the stock postings, which a person cannot reverse from the journal", () => {
    expect(SOURCE_TYPE_LABELS.STOCK_ADJUSTMENT).toBe("Stock adjustment");
    expect(SOURCE_TYPE_LABELS.TRANSIT_LOSS).toBe("Lost in transit");
    expect(canReverseType("STOCK_ADJUSTMENT")).toBe(false);
    expect(canReverseType("TRANSIT_LOSS")).toBe(false);
    expect(canReverseType("MANUAL")).toBe(true);
  });
});
