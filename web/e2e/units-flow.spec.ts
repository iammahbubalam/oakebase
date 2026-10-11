import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Products traded by the carton, end to end. The backend keeps every line quantity in the product's base unit
 * (the piece); the carton is only the unit a line was *entered* in. Audit 2026-10-11 B-1…B-3: a 2-carton order
 * showed "24 CTN", delivering/receiving a carton line used the wrong unit, and a 3-dozen invoice billed 299.9988.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
const pieceCode = uniqueCode("PC");
const cartonCode = uniqueCode("CT");
const sodaCode = uniqueCode("SODA");
const supplierName = "Dhaka Beverages";
let orderId: string;

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  const branch = await backend.createBranch(organization.id, "HQ", "Head office");
  const warehouse = await backend.createWarehouse(organization.id, "WH-A", "Main store");
  const customer = await backend.createCustomer(organization.id, uniqueCode("C"), "Test Shop");
  await backend.createSupplier(organization.id, uniqueCode("SUP"), supplierName);
  const piece = await backend.createUom(organization.id, pieceCode, "Piece");
  const carton = await backend.createUom(organization.id, cartonCode, "Carton");
  const soda = await backend.createProduct(organization.id, {
    code: sodaCode,
    name: "Soda 500 ml",
    baseUomId: piece.id,
  });
  await backend.createConversion(soda.id, carton.id, piece.id, "12"); // 1 carton = 12 pieces
  await backend.addStock(warehouse.id, soda.id, "100", "40");
  const created = await backend.createSalesOrder({
    organizationId: organization.id,
    branchId: branch.id,
    warehouseId: warehouse.id,
    customerId: customer.id,
    productId: soda.id,
    uomId: carton.id,
    quantity: "2",
    unitPrice: "500",
  });
  await backend.confirmSalesOrder(created.id);
  orderId = created.id;
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("the order reads 2 cartons at the carton price, with the 24 pieces beside it — never '24 carton'", async ({
  page,
}) => {
  await page.goto(url(`/sales/orders/${orderId}`));
  const row = page.getByRole("row").filter({ hasText: "Soda 500 ml" });
  await expect(row).toContainText(`2 ${cartonCode}`);
  await expect(row).toContainText(`= 24 ${pieceCode}`);
  await expect(row).toContainText(`৳500.00`);
  await expect(row).toContainText(`/ ${cartonCode}`);
  await expect(row).toContainText("৳1,000.00");
  await expect(row).not.toContainText(`24 ${cartonCode}`);
});

test("deliver: the open quantity is 24 pieces, delivering all of it finishes the order", async ({ page }) => {
  await page.goto(url(`/sales/orders/${orderId}`));
  await page.getByRole("link", { name: "Deliver goods" }).click();
  const soda = page.getByRole("group", { name: "Soda 500 ml" });
  await expect(soda).toContainText(`24 ${pieceCode}`);
  await expect(soda).not.toContainText(`${cartonCode}`);
  await expect(soda.getByLabel("Delivering now")).toHaveValue("24");
  await page.getByRole("button", { name: "Deliver goods" }).click();
  await page.waitForURL(/\/sales\/deliveries\/[0-9a-f-]{36}$/);
  await expect(page.getByRole("row").filter({ hasText: "Soda 500 ml" })).toContainText(`24 ${pieceCode}`);

  await page.goto(url(`/sales/orders/${orderId}`));
  await expect(page.getByText("Delivered", { exact: true }).first()).toBeVisible();
});

test("invoice: quantity 24 pieces; the order's price is kept, so the invoice is exactly ৳1,000.00", async ({
  page,
}) => {
  await page.goto(url("/sales/deliveries"));
  await page.getByRole("link", { name: /^DLV-/ }).first().click();
  await page.getByRole("link", { name: "Record sales invoice" }).click();
  const soda = page.getByRole("group", { name: "Soda 500 ml" });
  await expect(soda.getByLabel("Quantity billed")).toHaveValue("24");
  await expect(soda).toContainText(`per ${pieceCode}`);
  await page.getByRole("button", { name: "Record invoice" }).click();
  await page.waitForURL(/\/sales\/invoices\/[0-9a-f-]{36}$/);
  // 24 x 41.6667 = 1000.0008 would be wrong: the order's own quote, 2 x 500, is what is billed.
  await expect(page.getByText("৳1,000.00").first()).toBeVisible();
  await expect(page.getByText("৳1,000.0008")).toHaveCount(0);
});

test("purchase by the carton: 10 cartons are received as 120 pieces, all at once, at the right cost", async ({
  page,
}) => {
  await page.goto(url("/purchasing/orders/new"));
  await page.getByRole("combobox", { name: /^Supplier/ }).fill(supplierName);
  const line1 = page.getByRole("group", { name: "Line 1" });
  await line1.getByRole("combobox", { name: "Product" }).fill(sodaCode);
  await line1.getByLabel("Unit of line 1").selectOption({ index: 1 });
  await line1.getByLabel("Quantity").fill("10");
  await line1.getByLabel("Unit cost").fill("120");
  await expect(page.getByText("Order total").locator("..")).toContainText("৳1,200.00");
  await page.getByRole("button", { name: "Save draft" }).click();
  await page.waitForURL(/\/purchasing\/orders\/[0-9a-f-]{36}$/);
  await page.getByRole("button", { name: "Approve order" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Approve" }).click();
  await expect(page.getByRole("link", { name: "Receive goods" })).toBeVisible();
  await expect(page.getByRole("row").filter({ hasText: "Soda 500 ml" })).toContainText(`120 ${pieceCode}`);

  await page.getByRole("link", { name: "Receive goods" }).click();
  const soda = page.getByRole("group", { name: "Soda 500 ml" });
  await expect(soda).toContainText(`120 ${pieceCode}`); // open quantity, in pieces
  await expect(soda.getByLabel("Receiving now")).toHaveValue("120");
  await page.getByLabel(/^Warehouse/).selectOption({ label: "Main store (WH-A)" });
  await page.getByRole("button", { name: "Receive goods" }).click();
  await page.waitForURL(/\/purchasing\/receipts\/[0-9a-f-]{36}$/); // accepted: not refused as an over-receipt
  await expect(page.getByRole("row").filter({ hasText: "Soda 500 ml" })).toContainText("120");

  // Billing it asks for 120 pieces at the carton cost converted per piece, and totals the 1,200.00 that was ordered.
  await page.getByRole("link", { name: "Record supplier invoice" }).click();
  await expect(page.getByRole("group", { name: "Soda 500 ml" }).getByLabel("Quantity billed")).toHaveValue(
    "120",
  );
  await expect(page.getByText("Invoice total").locator("..")).toContainText("৳1,200.00");
});
