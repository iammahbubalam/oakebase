import { describe, expect, it } from "vitest";
import { SOURCE_DOC_LABELS, sourceDocumentHref } from "./source-document";

describe("sourceDocumentHref", () => {
  it("links the documents that have a page", () => {
    expect(sourceDocumentHref("acme", "GOODS_RECEIPT", "g-1")).toBe("/acme/purchasing/receipts/g-1");
    expect(sourceDocumentHref("acme", "DIRECT_PURCHASE", "d-1")).toBe("/acme/purchasing/direct/d-1");
    expect(sourceDocumentHref("acme", "DELIVERY", "dl-1")).toBe("/acme/sales/deliveries/dl-1");
    expect(sourceDocumentHref("acme", "SALES_ORDER", "so-1")).toBe("/acme/sales/orders/so-1");
  });

  it("has no link for an adjustment, a transfer or a type it does not know", () => {
    for (const type of ["ADJUSTMENT", "TRANSFER", "SOMETHING_NEW"]) {
      expect(sourceDocumentHref("acme", type, "x")).toBeNull();
    }
  });

  it("every linked type has a label", () => {
    for (const type of ["GOODS_RECEIPT", "DIRECT_PURCHASE", "DELIVERY", "SALES_ORDER"]) {
      expect(SOURCE_DOC_LABELS[type]).toBeTruthy();
    }
  });
});
