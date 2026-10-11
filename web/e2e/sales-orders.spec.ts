import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Sales orders in a fresh organization. Regression for the 2026-10-10 audit: Confirm showed
 * "Order confirmed" although the backend refused it (no stock) and the order stayed a draft.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
let order: { id: string; orderNo: string };
const riceCode = uniqueCode("RICE");
const milkCode = uniqueCode("MILK");
const caseCode = uniqueCode("CASE");
const caseUnit = uniqueCode("CS");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const branch = await backend.createBranch(org.id, "HQ", "Head office");
  const warehouse = await backend.createWarehouse(org.id, "WH-A", "Main store");
  const customer = await backend.createCustomer(org.id, uniqueCode("C"), "Test Shop");
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Piece");
  const product = await backend.createProduct(org.id, {
    code: uniqueCode("P"),
    name: "Milk",
    baseUomId: uom.id,
  });
  const rice = await backend.createProduct(org.id, { code: riceCode, name: "Rice 5 kg", baseUomId: uom.id });
  await backend.setProductPrice(org.id, rice.id, "70");
  await backend.createProduct(org.id, { code: milkCode, name: "Milk 1 L", baseUomId: uom.id }); // no price set
  const caseUom = await backend.createUom(org.id, caseUnit, "Carton");
  const soda = await backend.createProduct(org.id, { code: caseCode, name: "Soda", baseUomId: uom.id });
  await backend.createConversion(soda.id, caseUom.id, uom.id, "12");
  const created = await backend.createSalesOrder({
    organizationId: org.id,
    branchId: branch.id,
    warehouseId: warehouse.id,
    customerId: customer.id,
    productId: product.id,
    uomId: uom.id,
    quantity: "5",
    unitPrice: "10",
  });
  order = { id: created.id, orderNo: created.orderNo };
});

test.afterAll(async () => {
  await backend?.dispose();
});

test("the list opens with a heading and shows the order; a bogus status filter is ignored", async ({
  page,
}) => {
  await page.goto(`/${org.slug}/sales/orders?status=BOGUS`);
  await expect(page.getByRole("heading", { level: 1, name: "Sales orders" })).toBeVisible();
  await expect(page.getByRole("link", { name: order.orderNo })).toBeVisible();
  // 5 × 10.00, shown with the organization currency and grouping, not as a raw "50.0000".
  await expect(page.getByRole("row").filter({ hasText: order.orderNo })).toContainText("৳50.00");
});

test("a malformed id in the address reads as not found, never as a backend 'request not accepted' error", async ({
  page,
}) => {
  await page.goto(`/${org.slug}/sales/orders/not-an-id`);
  await expect(page.getByText("Not found, or not available to you.")).toBeVisible();
  await expect(page.getByText("COMMON.VALIDATION_FAILED")).toHaveCount(0);
});

test("Confirm with no stock is refused in the dialog and the order stays a draft", async ({ page }) => {
  await page.goto(`/${org.slug}/sales/orders/${order.id}`);
  await page.getByRole("button", { name: "Confirm order" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Confirm" }).click();

  const dialog = page.getByRole("alertdialog");
  await expect(dialog).toBeVisible();
  await expect(dialog.locator("[role=alert], [role=status]").first()).toBeVisible();
  await expect(page.getByText(`${order.orderNo} confirmed`)).toHaveCount(0);

  await page.reload();
  await expect(page.getByText("Draft", { exact: true }).first()).toBeVisible();
});

test("Cancel asks first, then cancels and the page shows the new status", async ({ page }) => {
  await page.goto(`/${org.slug}/sales/orders/${order.id}`);
  await page.getByRole("button", { name: "Cancel order" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Cancel order" }).click();
  await expect(page.getByText("Cancelled", { exact: true }).first()).toBeVisible();
  await expect(page.getByRole("button", { name: "Confirm order" })).toHaveCount(0);
});

test("create an order through the form: the list price is suggested; a product with no price must be priced by hand; a price can be changed on the order page", async ({
  page,
}) => {
  await page.goto(`/${org.slug}/sales/orders`);
  await page.getByRole("link", { name: "New sales order" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "New sales order" })).toBeVisible();

  await page.getByRole("combobox", { name: /^Customer/ }).fill("Test Shop");
  const line1 = page.getByRole("group", { name: "Line 1" });
  await line1.getByRole("combobox", { name: "Product" }).fill(riceCode);
  await expect(line1.getByLabel("Unit price")).toHaveValue("70"); // suggested from the catalog
  await expect(line1.getByText("List price")).toBeVisible();
  await line1.getByLabel("Quantity").fill("3");

  await page.getByRole("button", { name: "Add product" }).click();
  const line2 = page.getByRole("group", { name: "Line 2" });
  await line2.getByRole("combobox", { name: "Product" }).fill(milkCode);
  await expect(line2.getByText("No price set — enter one")).toBeVisible();
  await line2.getByLabel("Quantity").fill("2");

  // The product has no price anywhere: saving is refused on that line until one is typed.
  await expect(page.getByText("Order total").locator("..")).toContainText("৳210.00");
  await page.getByRole("button", { name: "Save draft" }).click();
  await expect(line2.getByText(/Enter the price per unit/)).toBeVisible();
  await line2.getByLabel("Unit price").fill("12.50");
  await expect(page.getByText("Order total").locator("..")).toContainText("৳235.00"); // 3 × 70 + 2 × 12.50

  await page.getByRole("button", { name: "Save draft" }).click();
  await page.waitForURL(/\/sales\/orders\/[0-9a-f-]{36}$/);
  await expect(page.getByText("This order is a draft. Confirm it")).toBeVisible();
  await expect(page.getByRole("button", { name: "Confirm order" })).toBeEnabled();
  await expect(page.getByText("৳235.00").first()).toBeVisible();

  // A price can still be changed while the order is a draft.
  await page.getByRole("button", { name: "Set price for line 2" }).click();
  await page.getByLabel(/^Unit price/).fill("15");
  await page.getByRole("button", { name: "Save price" }).click();
  await expect(page.getByText("৳240.00").first()).toBeVisible(); // 3 × 70 + 2 × 15
});

test("a product sold by the carton: the unit is chosen on the line and kept on the saved order", async ({
  page,
}) => {
  await page.goto(`/${org.slug}/sales/orders/new`);
  await page.getByRole("combobox", { name: /^Customer/ }).fill("Test Shop");
  const line1 = page.getByRole("group", { name: "Line 1" });
  await line1.getByRole("combobox", { name: "Product" }).fill(caseCode);
  await line1.getByLabel("Unit of line 1").selectOption({ index: 1 });
  await line1.getByLabel("Quantity").fill("2");
  await line1.getByLabel("Unit price").fill("500");
  await page.getByRole("button", { name: "Save draft" }).click();
  await page.waitForURL(/\/sales\/orders\/[0-9a-f-]{36}$/);
  await expect(page.getByText(caseUnit).first()).toBeVisible();
  await expect(page.getByText("৳1,000.00").first()).toBeVisible();
});
