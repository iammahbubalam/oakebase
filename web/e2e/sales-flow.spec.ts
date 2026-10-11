import { expect, test } from "./support/test";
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
  await expect(page.getByText("There are no deliveries to invoice yet.")).toBeVisible(); // the only delivery is fully invoiced

  await page.goto(url("/sales"));
  for (const name of ["Sales orders", "Deliveries", "Sales invoices", "Customer receipts"]) {
    await expect(page.getByRole("link", { name: new RegExp(name) })).toBeVisible();
  }
});

test("the customer's statement lists the invoice and both receipts, and the balance ends at zero", async ({
  page,
}) => {
  await page.goto(url("/customers"));
  await page
    .getByRole("row", { name: /Test Shop/ })
    .getByRole("link")
    .click();
  await page.getByRole("link", { name: "Statement" }).click();
  await expect(page.getByRole("heading", { level: 1, name: /Statement: Test Shop/ })).toBeVisible();
  await expect(page.getByText("Sales invoice")).toHaveCount(1);
  await expect(page.getByText("Customer receipt")).toHaveCount(2);
  // 700.00 invoiced, 2 receipts: the last balance is zero.
  await expect(page.getByRole("columnheader", { name: "Balance" })).toBeVisible();
  await expect(page.locator("tbody tr").last().locator("data").last()).toHaveAttribute("value", "0.0000");

  // With a start date the balance is still the true one: the backend counts it from the first document (F-004).
  await page.getByLabel("From date").fill("2000-01-01");
  await expect(page).toHaveURL(/from=2000-01-01/);
  await expect(page.getByRole("columnheader", { name: "Balance" })).toBeVisible();
  await expect(page.locator("tbody tr").last().locator("data").last()).toHaveAttribute("value", "0.0000");
});

test("the sales invoice page shows the entries it posted to the books", async ({ page }) => {
  await page.goto(url("/sales/invoices"));
  await page.getByRole("row").nth(1).getByRole("link").click();
  await expect(page.getByRole("heading", { name: "Journal" })).toBeVisible();
  await expect(page.getByRole("cell", { name: /Accounts Receivable/ })).toBeVisible();
  await expect(page.getByRole("cell", { name: /Sales Revenue/ })).toBeVisible();
});

test("business flow: after the sale, the stock went down by what was delivered and the books agree", async ({
  page,
}) => {
  await page.goto(url("/inventory/stock"));
  await expect(page.getByRole("row", { name: /Milk.*\b90\b/ })).toBeVisible(); // 100 − 10 delivered

  await page.goto(url("/accounting/trial-balance"));
  await expect(page.getByText("Debits equal credits.")).toBeVisible();
  await expect(page.getByRole("link", { name: /Sales Revenue/ })).toBeVisible();
  await expect(page.getByRole("link", { name: /Accounts Receivable/ })).toBeVisible();
});

test("a delivery that is fully invoiced says so and no longer offers an invoice (F-006)", async ({
  page,
}) => {
  await page.goto(url("/sales/deliveries"));
  await page.getByRole("link", { name: /^DLV-/ }).first().click();
  await expect(page.getByText("Invoiced", { exact: true })).toBeVisible();
  await expect(page.getByRole("link", { name: "Record sales invoice" })).toHaveCount(0);
  const id = page.url().split("/").pop();
  await page.goto(url(`/sales/invoices/new?deliveryId=${id}`));
  await expect(page.getByText(/has nothing left to invoice/)).toBeVisible();
  await page.goto(url("/sales/invoices/new"));
  await expect(page.getByText("There are no deliveries to invoice yet.")).toBeVisible();
});

test("the invoices list can be narrowed by payment: the paid invoice is under Paid, not under Unpaid", async ({
  page,
}) => {
  await page.goto(url("/sales/invoices?paymentStatus=UNPAID"));
  await expect(page.getByRole("heading", { level: 1, name: "Sales invoices" })).toBeVisible();
  await expect(page.getByRole("link", { name: /^SINV-/ })).toHaveCount(0);
  await page.goto(url("/sales/invoices?paymentStatus=PAID"));
  await expect(page.getByRole("link", { name: /^SINV-/ })).toHaveCount(1);
  await page.getByLabel("Payment").selectOption("");
  await expect(page).not.toHaveURL(/paymentStatus/);
  await page.goto(url("/sales/invoices?paymentStatus=nonsense"));
  await expect(page.getByRole("link", { name: /^SINV-/ })).toHaveCount(1); // a bad value reads as "all"
});

test("the deliveries list can be narrowed by invoicing: the invoiced delivery is under Invoiced, not under Not invoiced yet", async ({
  page,
}) => {
  await page.goto(url("/sales/deliveries?invoiceStatus=NOT_INVOICED"));
  await expect(page.getByRole("heading", { level: 1, name: "Deliveries" })).toBeVisible();
  await expect(page.getByRole("link", { name: /^DLV-/ })).toHaveCount(0);
  await page.goto(url("/sales/deliveries?invoiceStatus=INVOICED"));
  await expect(page.getByRole("link", { name: /^DLV-/ })).toHaveCount(1);
});
