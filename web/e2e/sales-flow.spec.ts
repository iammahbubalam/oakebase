import { expect, test } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";
import { minutesFromNowInDhaka } from "./support/time";

/**
 * The end of the order-to-cash chain through the UI, in a fresh organization with stock: deliver a confirmed
 * order → invoice the delivery → receive the customer's money in two parts → the invoice is Paid.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
let order: { id: string; orderNo: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  const branch = await backend.createBranch(organization.id, "HQ", "Head office");
  const warehouse = await backend.createWarehouse(organization.id, "WH-A", "Main store");
  const customer = await backend.createCustomer(organization.id, uniqueCode("C"), "Test Shop");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Piece");
  const product = await backend.createProduct(organization.id, {
    code: uniqueCode("P"),
    name: "Milk",
    baseUomId: uom.id,
  });
  await backend.addStock(warehouse.id, product.id, "100", "40");
  const created = await backend.createSalesOrder({
    organizationId: organization.id,
    branchId: branch.id,
    warehouseId: warehouse.id,
    customerId: customer.id,
    productId: product.id,
    uomId: uom.id,
    quantity: "10",
    unitPrice: "70",
  });
  await backend.confirmSalesOrder(created.id);
  order = { id: created.id, orderNo: created.orderNo };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("deliver the order, then invoice that delivery from its page: pre-filled, nothing re-typed", async ({
  page,
}) => {
  await page.goto(url(`/sales/orders/${order.id}`));
  await page.getByRole("link", { name: "Deliver goods" }).click();
  await page.getByRole("button", { name: "Deliver goods" }).click();
  await page.waitForURL(/\/sales\/deliveries\/[0-9a-f-]{36}$/);

  await page.getByRole("link", { name: "Record sales invoice" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Record sales invoice" })).toBeVisible();
  const milk = page.getByRole("group", { name: "Milk" });
  await expect(milk.getByLabel("Quantity billed")).toHaveValue("10");
  await expect(milk.getByLabel("Unit price")).toHaveValue("70"); // the order's price
  await expect(page.getByText("Invoice total").locator("..")).toContainText("৳700.00");
  await expect(page.getByLabel("Dated")).not.toHaveValue("");
  expect(minutesFromNowInDhaka(await page.getByLabel("Dated").inputValue())).toBeLessThan(3);

  await page.getByRole("button", { name: "Record invoice" }).click();
  await page.waitForURL(/\/sales\/invoices\/[0-9a-f-]{36}$/);
  await expect(page.getByText("Unpaid", { exact: true }).first()).toBeVisible();
  await expect(page.getByText("৳700.00").first()).toBeVisible();
});

test("receive the money in two parts: the balance is pre-filled, the status follows, then no button is left", async ({
  page,
}) => {
  await page.goto(url("/sales/invoices"));
  await page.getByRole("row").nth(1).getByRole("link").click(); // the (only) invoice of this organization
  await page.getByRole("link", { name: "Record receipt" }).click();
  await expect(page.getByLabel(/^Amount received/)).toHaveValue("700");
  expect(minutesFromNowInDhaka(await page.getByLabel("Received on").inputValue())).toBeLessThan(3);

  await page.getByLabel(/^Amount received/).fill("800"); // more than owed: refused before sending
  await page.getByRole("button", { name: "Record receipt" }).click();
  await expect(page.getByText("At most 700 is still owed.")).toBeVisible();

  await page.getByLabel(/^Amount received/).fill("200");
  await page.getByRole("button", { name: "Record receipt" }).click();
  await page.waitForURL(/\/sales\/receipts\/[0-9a-f-]{36}$/);
  await expect(page.getByRole("heading", { level: 1, name: /^Receipt / })).toBeVisible();

  await page.goto(url("/sales/invoices"));
  await page.getByRole("row").nth(1).getByRole("link").click(); // the (only) invoice of this organization
  await expect(page.getByText("Partially paid", { exact: true }).first()).toBeVisible();
  await page.getByRole("link", { name: "Record receipt" }).click();
  await expect(page.getByLabel(/^Amount received/)).toHaveValue("500");
  await page.getByRole("button", { name: "Record receipt" }).click();
  await page.waitForURL(/\/sales\/receipts\/[0-9a-f-]{36}$/);

  await page.goto(url("/sales/invoices"));
  await page.getByRole("row").nth(1).getByRole("link").click(); // the (only) invoice of this organization
  await expect(page.getByText("Paid", { exact: true }).first()).toBeVisible();
  await expect(page.getByRole("link", { name: "Record receipt" })).toHaveCount(0);
});

test("the lists and their entry steps: nothing owed, deliveries to invoice, the hub's four cards", async ({
  page,
}) => {
  await page.goto(url("/sales/receipts"));
  await page.getByRole("link", { name: "Record receipt" }).click();
  await expect(page.getByText("Nothing is waiting to be received.")).toBeVisible();

  await page.goto(url("/sales/invoices"));
  await page.getByRole("link", { name: "New sales invoice" }).click();
  await expect(page.getByRole("link", { name: /^Record an invoice for DLV-/ }).first()).toBeVisible();

  await page.goto(url("/sales"));
  for (const name of ["Sales orders", "Deliveries", "Sales invoices", "Customer receipts"]) {
    await expect(page.getByRole("link", { name: new RegExp(name) })).toBeVisible();
  }
});
