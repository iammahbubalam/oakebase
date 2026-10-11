import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/data/api/errors";

/**
 * The "choose a document" steps of Record payment / receipt / invoice (audit 2026-10-11 H-2). They read a whole
 * history until the backend can filter (F-005, F-006), so they take a supplier / customer, pass it to the endpoint, and
 * fail with a message the page can show — not with a crash — when the history is too long.
 */
const GET = vi.fn();
vi.mock("@/data/api/server", async () => {
  const { dataOrThrow } = await import("@/data/api/result");
  return { serverApi: { GET: (...a: unknown[]) => GET(...a) }, unwrap: dataOrThrow };
});

const emptyPage = { data: { items: [], nextCursor: null }, response: new Response(null, { status: 200 }) };
const endlessPage = {
  data: { items: [], nextCursor: "more" },
  response: new Response(null, { status: 200 }),
};
const queriesSent = () =>
  GET.mock.calls.map(([, init]) => (init as { params: { query: object } }).params.query);

beforeEach(() => {
  GET.mockReset();
  GET.mockResolvedValue(emptyPage);
});

const CHOOSERS = [
  [
    "open payables",
    "supplierId",
    async () => (await import("./purchasing/payments/loaders")).loadOpenPayables,
  ],
  [
    "supplier-invoice receipts",
    "supplierId",
    async () => (await import("./purchasing/invoices/loaders")).loadInvoiceableReceipts,
  ],
  [
    "open receivables",
    "customerId",
    async () => (await import("./sales/receipts/loaders")).loadOpenReceivables,
  ],
  [
    "invoiceable deliveries",
    "customerId",
    async () => (await import("./sales/invoices/loaders")).loadInvoiceableDeliveries,
  ],
] as const;

describe.each(CHOOSERS)("%s", (_name, param, getLoader) => {
  it(`sends the ${param} to every endpoint it reads`, async () => {
    const load = await getLoader();
    await load("org-1", "party-1");
    const queries = queriesSent();
    expect(queries.length).toBeGreaterThan(0);
    for (const query of queries) expect(query).toMatchObject({ organizationId: "org-1", [param]: "party-1" });
  });

  it("without a party it reads the whole history (no filter sent)", async () => {
    const load = await getLoader();
    await load("org-1");
    for (const query of queriesSent()) expect((query as Record<string, unknown>)[param]).toBeUndefined();
  });

  it("a history that never ends fails as an ApiError the page can show, not a crash", async () => {
    GET.mockResolvedValue(endlessPage);
    const load = await getLoader();
    const failure = await load("org-1").catch((e: unknown) => e);
    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({ code: "WEB.LIST_TOO_LONG" });
  });
});

describe("the backend does the filtering (F-005, F-006)", () => {
  it("the payment choosers ask only for what is owed", async () => {
    const { loadOpenPayables } = await import("./purchasing/payments/loaders");
    const { loadOpenReceivables } = await import("./sales/receipts/loaders");
    await loadOpenPayables("org-1");
    await loadOpenReceivables("org-1");
    for (const query of queriesSent()) {
      expect(query).toMatchObject({ paymentStatus: ["UNPAID", "PARTIALLY_PAID"] });
    }
  });

  it("the invoice choosers ask only for what can still be billed", async () => {
    const { loadInvoiceableReceipts } = await import("./purchasing/invoices/loaders");
    const { loadInvoiceableDeliveries } = await import("./sales/invoices/loaders");
    await loadInvoiceableReceipts("org-1");
    await loadInvoiceableDeliveries("org-1");
    for (const query of queriesSent()) {
      expect(query).toMatchObject({ invoiceStatus: ["NOT_INVOICED", "PARTIALLY_INVOICED"] });
    }
  });

  it("a short page with a next cursor is not the end: the loader follows it", async () => {
    const { loadOpenReceivables } = await import("./sales/receipts/loaders");
    GET.mockReset();
    GET.mockResolvedValueOnce({
      data: { items: [], nextCursor: "more" },
      response: new Response(null, { status: 200 }),
    }).mockResolvedValueOnce({
      data: { items: [], nextCursor: null },
      response: new Response(null, { status: 200 }),
    });
    await loadOpenReceivables("org-1");
    expect(GET).toHaveBeenCalledTimes(2);
    expect(queriesSent()[1]).toMatchObject({ cursor: "more" });
  });
});
