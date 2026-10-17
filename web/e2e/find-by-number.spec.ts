import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/** F-009: documents are found by number, and sales orders by customer, on the real backend. The server does the searching (no client-side filtering). */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
let orders: { first: string; second: string };
let customers: { seagull: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const shop = await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE");
  const seagull = await backend.createCustomer(org.id, uniqueCode("C"), "Seagull Hotel");
  const banani = await backend.createCustomer(org.id, uniqueCode("C"), "Banani Mart");
  customers = { seagull: seagull.id };
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const product = await backend.createProduct(org.id, {
    code: uniqueCode("MLK"),
    name: "Fresh milk",
    baseUomId: uom.id,
  });
  const make = (customerId: string) =>
    backend.createSalesOrder({
      organizationId: org.id,
      locationId: shop.id,
      customerId,
      productId: product.id,
      uomId: uom.id,
      quantity: "1",
      unitPrice: "75",
    });
  const first = await make(seagull.id);
  const second = await make(banani.id);
  orders = { first: first.orderNo, second: second.orderNo };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("a sales order is found by its number; clearing the box brings the list back", async ({ page }) => {
  await page.goto(url("/sales/orders"));
  await page.waitForLoadState("networkidle");
  const rows = page.getByRole("row").filter({ hasText: /SO-/ });
  await expect(rows).toHaveCount(2);
  await page.getByRole("searchbox", { name: "Find a sales order by number" }).fill(orders.second);
  await expect(page).toHaveURL(new RegExp(`q=${orders.second}`));
  await expect(rows).toHaveCount(1);
  await expect(rows.first()).toContainText(orders.second);
  await page.getByRole("searchbox", { name: "Find a sales order by number" }).fill("");
  await expect(rows).toHaveCount(2);
});

test("part of a number finds it too, and nothing matching says so", async ({ page }) => {
  await page.goto(url("/sales/orders"));
  await page.waitForLoadState("networkidle");
  const tail = orders.first.slice(-3);
  await page.getByRole("searchbox", { name: "Find a sales order by number" }).fill(tail);
  await expect(page.getByRole("row").filter({ hasText: orders.first })).toHaveCount(1);
  await page.getByRole("searchbox", { name: "Find a sales order by number" }).fill("ZZZ-NOT-A-NUMBER");
  await expect(page.getByText("No sales orders match these filters.")).toBeVisible();
});

test("sales orders narrow by customer, and the search combines with it", async ({ page }) => {
  await page.goto(url(`/sales/orders?customerId=${customers.seagull}`));
  await page.waitForLoadState("networkidle");
  const rows = page.getByRole("row").filter({ hasText: /SO-/ });
  await expect(rows).toHaveCount(1);
  await expect(rows.first()).toContainText("Seagull Hotel");
  await page.goto(url(`/sales/orders?customerId=${customers.seagull}&q=${orders.second}`));
  await expect(page.getByText("No sales orders match these filters.")).toBeVisible();
});

test("every document list has its number search, and an over-long or odd text reads as no search", async ({
  page,
}) => {
  const lists: [string, string][] = [
    ["/sales/orders", "sales order"],
    ["/sales/deliveries", "delivery"],
    ["/sales/invoices", "sales invoice"],
    ["/sales/receipts", "customer receipt"],
    ["/purchasing/orders", "purchase order"],
    ["/purchasing/receipts", "goods receipt"],
    ["/purchasing/invoices", "supplier invoice"],
    ["/purchasing/payments", "supplier payment"],
    ["/purchasing/direct", "direct purchase"],
  ];
  for (const [path, noun] of lists) {
    await page.goto(url(`${path}?q=${"x".repeat(150)}`));
    await expect(page.getByRole("searchbox", { name: `Find a ${noun} by number` }), path).toBeVisible();
    await expect(page.getByText(/not accepted|VALIDATION_FAILED|Something went wrong/), path).toHaveCount(0);
    await page.goto(url(`${path}?q=100%25_off`)); // % and _ are plain characters, not wildcards
    await expect(page.getByRole("heading", { level: 1 }), path).toBeVisible();
    await expect(page.getByText(/Something went wrong/), path).toHaveCount(0);
  }
});
