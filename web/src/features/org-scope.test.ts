import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";

/**
 * Rule F5 / 16: a record of another organization reads as "not found" — with the same code a
 * nonexistent id gives, or the pair would reveal which ids are real. Every loader that fetches one
 * record by id is run against a record that belongs to someone else; removing its comparison turns
 * its row red (audit 2026-10-11, H-4: all 682 tests stayed green without it).
 */
const GET = vi.fn();

vi.mock("@/data/api/server", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { serverApi: { GET: (...a: unknown[]) => GET(...a) }, unwrap: dataOrThrow };
});

const ok = (data: unknown) => ({ data, response: new Response(null, { status: 200 }) });
/** An empty page and an empty array at once, so whatever shape a side request is read as, it works. */
const empty = () => Object.assign([], { items: [], nextCursor: null });

const MINE = "org-mine";
const OTHER = "org-other";

/** The one record loaded by id belongs to `owner`; every other request answers empty. */
function serve(owner: string) {
  GET.mockImplementation(async (path: string) =>
    ok(/\/\{id\}$/.test(path) ? { id: "rec-1", organizationId: owner, reversalOfId: null } : empty()),
  );
}

type Case = { name: string; code: string; run: () => Promise<unknown> };

const cases: Case[] = [
  {
    name: "customer",
    code: "CUSTOMER.NOT_FOUND",
    run: async () => (await import("./customer/customers/loaders")).loadCustomer(MINE, "rec-1"),
  },
  {
    name: "supplier",
    code: "SUPPLIER.NOT_FOUND",
    run: async () => (await import("./supplier/suppliers/loaders")).loadSupplier(MINE, "rec-1"),
  },
  {
    name: "product detail",
    code: "PRODUCT.NOT_FOUND",
    run: async () =>
      (await import("./catalog/products/loaders")).loadProductDetail(MINE, "rec-1", { withPrice: false }),
  },
  {
    name: "product for edit",
    code: "PRODUCT.NOT_FOUND",
    run: async () => (await import("./catalog/products/loaders")).loadProductForEdit(MINE, "rec-1"),
  },
  {
    name: "purchase order",
    code: "PURCHASING.PURCHASE_ORDER_NOT_FOUND",
    run: async () => (await import("./purchasing/orders/loaders")).loadPurchaseOrderDetail(MINE, "rec-1"),
  },
  {
    name: "receive-goods context",
    code: "PURCHASING.PURCHASE_ORDER_NOT_FOUND",
    run: async () => (await import("./purchasing/receipts/loaders")).loadReceiveContext(MINE, "rec-1"),
  },
  {
    name: "goods receipt",
    code: "PURCHASING.GRN_NOT_FOUND",
    run: async () => (await import("./purchasing/receipts/loaders")).loadGoodsReceiptDetail(MINE, "rec-1"),
  },
  {
    name: "supplier invoice",
    code: "PURCHASING.SUPPLIER_INVOICE_NOT_FOUND",
    run: async () => (await import("./purchasing/invoices/loaders")).loadSupplierInvoiceDetail(MINE, "rec-1"),
  },
  {
    name: "supplier-invoice context (receipt)",
    code: "PURCHASING.GRN_NOT_FOUND",
    run: async () => (await import("./purchasing/invoices/loaders")).loadInvoiceContext(MINE, "rec-1"),
  },
  {
    name: "supplier payment",
    code: "PURCHASING.SUPPLIER_PAYMENT_NOT_FOUND",
    run: async () => (await import("./purchasing/payments/loaders")).loadSupplierPaymentDetail(MINE, "rec-1"),
  },
  {
    name: "payable document (invoice)",
    code: "PURCHASING.PAID_DOCUMENT_NOT_FOUND",
    run: async () =>
      (await import("./purchasing/payments/loaders")).loadPayableDocument(MINE, "SUPPLIER_INVOICE", "rec-1"),
  },
  {
    name: "payable document (direct purchase)",
    code: "PURCHASING.PAID_DOCUMENT_NOT_FOUND",
    run: async () =>
      (await import("./purchasing/payments/loaders")).loadPayableDocument(MINE, "DIRECT_PURCHASE", "rec-1"),
  },
  {
    name: "direct purchase",
    code: "PURCHASING.DIRECT_PURCHASE_NOT_FOUND",
    run: async () => (await import("./purchasing/direct/loaders")).loadDirectPurchaseDetail(MINE, "rec-1"),
  },
  {
    name: "sales order",
    code: "SALES.SALES_ORDER_NOT_FOUND",
    run: async () => (await import("./sales/orders/loaders")).loadSalesOrderDetail(MINE, "rec-1"),
  },
  {
    name: "deliver-goods context",
    code: "SALES.SALES_ORDER_NOT_FOUND",
    run: async () => (await import("./sales/deliveries/loaders")).loadDeliverContext(MINE, "rec-1"),
  },
  {
    name: "delivery",
    code: "SALES.DELIVERY_NOT_FOUND",
    run: async () => (await import("./sales/deliveries/loaders")).loadDeliveryDetail(MINE, "rec-1"),
  },
  {
    name: "sales invoice",
    code: "SALES.SALES_INVOICE_NOT_FOUND",
    run: async () => (await import("./sales/invoices/loaders")).loadSalesInvoiceDetail(MINE, "rec-1"),
  },
  {
    name: "sales-invoice context (delivery)",
    code: "SALES.DELIVERY_NOT_FOUND",
    run: async () => (await import("./sales/invoices/loaders")).loadInvoiceContext(MINE, "rec-1"),
  },
  {
    name: "customer receipt",
    code: "SALES.CUSTOMER_RECEIPT_NOT_FOUND",
    run: async () => (await import("./sales/receipts/loaders")).loadCustomerReceiptDetail(MINE, "rec-1"),
  },
  {
    name: "receivable invoice",
    code: "SALES.SALES_INVOICE_NOT_FOUND",
    run: async () => (await import("./sales/receipts/loaders")).loadReceivableInvoice(MINE, "rec-1"),
  },
];

async function outcome(run: () => Promise<unknown>) {
  try {
    await run();
    return { threw: false as const };
  } catch (error) {
    return { threw: true as const, error };
  }
}

describe("another organization's record reads as not found", () => {
  beforeEach(() => GET.mockReset());

  it.each(cases)("$name", async ({ code, run }) => {
    serve(OTHER);
    const result = await outcome(run);
    expect(result.threw, "must not return the other organization's record").toBe(true);
    if (!result.threw) return;
    expect(result.error).toBeInstanceOf(ApiError);
    expect((result.error as ApiError).status).toBe(404);
    expect((result.error as ApiError).code).toBe(code);
  });

  // The control: the same loader, a record that is mine, is not refused as "not found". (It may still fail later on
  // the bare test data — only the not-found refusal is excluded.)
  it.each(cases)("$name — my own record is not refused as not found", async ({ code, run }) => {
    serve(MINE);
    const result = await outcome(run);
    if (!result.threw) return;
    if (result.error instanceof ApiError) expect(result.error.code).not.toBe(code);
  });
});
