import { expect, test } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Sales orders in a fresh organization. Regression for the 2026-10-10 audit: Confirm showed
 * "Order confirmed" although the backend refused it (no stock) and the order stayed a draft.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
let order: { id: string; orderNo: string };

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
