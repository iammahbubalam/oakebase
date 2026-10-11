import { readdirSync, statSync } from "node:fs";
import { join } from "node:path";
import { beforeEach, describe, expect, it, vi } from "vitest";

/**
 * Rule E6: every write says what it made stale. `useApiMutation` is replaced by a recorder, every `use…`
 * hook of every `mutations.ts` is built, and the keys its `invalidates` returns are checked — so replacing
 * `invalidates` with `() => []` (which left every test green, audit 2026-10-11 M-8) now fails by name.
 */
type Options = {
  invalidates: (data: unknown, variables: unknown) => readonly (readonly unknown[])[];
  refresh?: boolean;
};
const recorded: Options[] = [];

vi.mock("@/data/query/mutation", async (importOriginal) => ({
  ...(await importOriginal<object>()),
  useApiMutation: (options: Options) => {
    recorded.push(options);
    return {};
  },
}));

const ORG = "org-1";
/** Any property read answers a string, so `invalidates: (c) => [keys.detail(ORG, c.id)]` can run on bare data. */
const anything = new Proxy({}, { get: () => "x" });

const ROOT = `${join(process.cwd(), "src", "features")}/`;
function mutationFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) return mutationFiles(path);
    return name === "mutations.ts" ? [path] : [];
  });
}
const files = mutationFiles(ROOT).map((f) => f.slice(ROOT.length));

/** Hooks that deliberately invalidate nothing — each says why; the page's server-rendered data is refreshed instead. */
const REFRESH_ONLY = new Set([
  "catalog/products/mutations.ts#useAddConversion",
  "catalog/products/mutations.ts#useDeleteConversion",
  "catalog/products/mutations.ts#useSetPrice",
]);

/** Hooks that take something other than plain ids. */
const ARGS: Record<string, unknown[]> = {
  "organization/company/mutations.ts#useUpdateCompany": [{ id: ORG, version: 1 }],
};

async function hooksOf(file: string) {
  const loaded = (await import(`./${file.replace(/\.ts$/, "")}`)) as Record<string, unknown>;
  return Object.entries(loaded).filter(([name, v]) => name.startsWith("use") && typeof v === "function") as [
    string,
    (...args: unknown[]) => unknown,
  ][];
}

describe("every write states what it made stale", () => {
  beforeEach(() => {
    recorded.length = 0;
  });

  it("finds the mutation files (the scan itself works)", () => {
    expect(files.length).toBeGreaterThan(20);
  });

  describe.each(files)("%s", (file) => {
    it("each hook invalidates organization-scoped keys, or is refresh-only on purpose", async () => {
      const hooks = await hooksOf(file);
      expect(hooks.length).toBeGreaterThan(0);
      for (const [name, hook] of hooks) {
        recorded.length = 0;
        hook(...(ARGS[`${file}#${name}`] ?? [ORG, "id-1", "id-2", "id-3", "Asia/Dhaka"]));
        expect(recorded, `${name} builds one useApiMutation`).toHaveLength(1);
        const options = recorded[0]!;
        const keys = options.invalidates(anything, anything);
        const label = `${file}#${name}`;
        if (REFRESH_ONLY.has(label)) {
          expect(keys, label).toEqual([]);
          expect(options.refresh, `${label} refreshes the page instead`).toBe(true);
          continue;
        }
        expect(keys.length, `${label} invalidates nothing`).toBeGreaterThan(0);
        for (const key of keys) {
          // Inside this organization, or one of the few lists shared by all (units, tax codes, my sessions).
          const scoped = key[0] === "global" || JSON.stringify(key.slice(0, 2)).includes(ORG);
          expect(scoped, `${label}: a key outside this organization: ${JSON.stringify(key)}`).toBe(true);
        }
      }
    });
  });
});

/**
 * What the document chain must make stale — the lists whose rows or status the write changes. A write that
 * forgets one leaves a cached list showing the old status until the next full load.
 */
const STALE_AFTER: [
  label: string,
  args: unknown[],
  expected: () => Promise<readonly (readonly unknown[])[]>,
][] = [
  [
    "purchasing/orders/mutations.ts#usePurchaseOrderCommand",
    [ORG, "o-1"],
    async () => {
      const { purchasingKeys } = await import("./purchasing/orders/keys");
      return [purchasingKeys.all(ORG), purchasingKeys.detail(ORG, "o-1")];
    },
  ],
  [
    "purchasing/receipts/mutations.ts#useCreateGoodsReceipt",
    [ORG],
    async () => {
      const { receiptsKeys } = await import("./purchasing/receipts/keys");
      const { purchasingKeys } = await import("./purchasing/orders/keys");
      return [receiptsKeys.all(ORG), purchasingKeys.all(ORG)];
    },
  ],
  [
    "purchasing/receipts/mutations.ts#useReverseGoodsReceipt",
    [ORG, "r-1"],
    async () => {
      const { receiptsKeys } = await import("./purchasing/receipts/keys");
      const { purchasingKeys } = await import("./purchasing/orders/keys");
      return [receiptsKeys.all(ORG), receiptsKeys.detail(ORG, "r-1"), purchasingKeys.all(ORG)];
    },
  ],
  [
    "purchasing/payments/mutations.ts#useCreateSupplierPayment",
    [ORG],
    async () => {
      const { paymentsKeys } = await import("./purchasing/payments/keys");
      const { invoicesKeys } = await import("./purchasing/invoices/keys");
      return [paymentsKeys.all(ORG), invoicesKeys.all(ORG)];
    },
  ],
  [
    "sales/deliveries/mutations.ts#useRecordDelivery",
    [ORG],
    async () => {
      const { deliveriesKeys } = await import("./sales/deliveries/keys");
      const { salesOrdersKeys } = await import("./sales/orders/keys");
      return [deliveriesKeys.all(ORG), salesOrdersKeys.all(ORG)];
    },
  ],
  [
    "sales/deliveries/mutations.ts#useReverseDelivery",
    [ORG, "d-1"],
    async () => {
      const { deliveriesKeys } = await import("./sales/deliveries/keys");
      const { salesOrdersKeys } = await import("./sales/orders/keys");
      return [deliveriesKeys.all(ORG), salesOrdersKeys.all(ORG)];
    },
  ],
  [
    "sales/invoices/mutations.ts#useRecordSalesInvoice",
    [ORG],
    async () => {
      const { salesInvoicesKeys } = await import("./sales/invoices/keys");
      return [salesInvoicesKeys.all(ORG)];
    },
  ],
  [
    "sales/receipts/mutations.ts#useRecordCustomerReceipt",
    [ORG],
    async () => {
      const { customerReceiptsKeys } = await import("./sales/receipts/keys");
      const { salesInvoicesKeys } = await import("./sales/invoices/keys");
      return [customerReceiptsKeys.all(ORG), salesInvoicesKeys.all(ORG)];
    },
  ],
  [
    "sales/orders/mutations.ts#useSalesOrderCommand",
    [ORG, "o-1"],
    async () => {
      const { salesOrdersKeys } = await import("./sales/orders/keys");
      return [salesOrdersKeys.all(ORG)];
    },
  ],
];

describe("the document chain makes the right lists stale", () => {
  beforeEach(() => {
    recorded.length = 0;
  });

  it.each(STALE_AFTER)("%s", async (label, args, expected) => {
    const [file, name] = label.split("#") as [string, string];
    const hook = (await hooksOf(file)).find(([n]) => n === name)?.[1];
    expect(hook, `${label} exists`).toBeDefined();
    hook!(...args);
    const keys = recorded[0]!.invalidates(anything, anything).map((k) => JSON.stringify(k));
    for (const key of await expected()) expect(keys).toContain(JSON.stringify(key));
    expect(recorded[0]!.refresh, "the server-rendered page is refreshed too").toBe(true);
  });
});
