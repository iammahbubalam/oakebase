import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";
import { minutesFromNowInDhaka } from "./support/time";

/**
 * The first half of the purchase chain through the UI, in a fresh organization, with no id typed and
 * no URL typed: create a purchase order → approve → receive part → receive the rest.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
const supplierName = "Sylhet Tea Estates";
const teaCode = uniqueCode("TEA");
const riceCode = uniqueCode("RICE");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  await backend.createBranch(organization.id, "HQ", "Head office");
  await backend.createWarehouse(organization.id, "WH-A", "Main store");
  await backend.createSupplier(organization.id, uniqueCode("SUP"), supplierName);
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Pack");
  await backend.createProduct(organization.id, { code: teaCode, name: "Tea 250 g", baseUomId: uom.id });
  await backend.createProduct(organization.id, { code: riceCode, name: "Rice 5 kg", baseUomId: uom.id });
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("create a purchase order from the list: type the supplier and the products, see the total, save the draft", async ({
  page,
}) => {
  await page.goto(url("/purchasing/orders"));
  await expect(page.getByText("No purchase orders you can see yet.")).toBeVisible();
  await page.getByRole("link", { name: "New purchase order" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "New purchase order" })).toBeVisible();

  await page.getByRole("combobox", { name: /^Supplier/ }).fill(supplierName);
  const line1 = page.getByRole("group", { name: "Line 1" });
  await line1.getByRole("combobox", { name: "Product" }).fill(teaCode);
  await line1.getByLabel("Quantity").fill("10");
  await line1.getByLabel("Unit cost").fill("50.50");

  await page.getByRole("button", { name: "Add product" }).click();
  const line2 = page.getByRole("group", { name: "Line 2" });
  await line2.getByRole("combobox", { name: "Product" }).fill(riceCode);
  await line2.getByLabel("Quantity").fill("4");
  await line2.getByLabel("Unit cost").fill("120");

  // 10 × 50.50 + 4 × 120 = 985.00 — exact, with the organization's currency.
  await expect(page.getByText("Order total").locator("..")).toContainText("৳985.00");

  await page.getByRole("button", { name: "Save draft" }).click();
  await page.waitForURL(/\/purchasing\/orders\/[0-9a-f-]{36}$/);
  await expect(page.getByRole("heading", { level: 1, name: /^Purchase order PO-/ })).toBeVisible();
  await expect(page.getByText("This order is a draft.")).toBeVisible();
  await expect(page.getByRole("link", { name: "Receive goods" })).toHaveCount(0); // not approved yet
});

test("approve it: the next step, Receive goods, appears", async ({ page }) => {
  await page.goto(url("/purchasing/orders"));
  await page.getByRole("link", { name: /^PO-/ }).first().click();
  await page.getByRole("button", { name: "Approve order" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Approve" }).click();
  await expect(page.getByRole("link", { name: "Receive goods" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Approve order" })).toHaveCount(0);
});

test("receive part of the delivery: the order becomes Partially received", async ({ page }) => {
  await page.goto(url("/purchasing/orders"));
  await page.getByRole("link", { name: /^PO-/ }).first().click();
  await page.getByRole("link", { name: "Receive goods" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Receive goods" })).toBeVisible();

  const tea = page.getByRole("group", { name: "Tea 250 g" });
  await expect(tea.getByLabel("Receiving now")).toHaveValue("10"); // pre-filled with what is open
  await page.getByLabel(/^Warehouse/).selectOption({ label: "Main store (WH-A)" });

  // Too much is refused before anything is sent.
  await tea.getByLabel("Receiving now").fill("11");
  await page.getByRole("button", { name: "Receive goods" }).click();
  await expect(page.getByText("Only 10 still to receive.")).toBeVisible();

  await tea.getByLabel("Receiving now").fill("6");
  await page.getByRole("group", { name: "Rice 5 kg" }).getByLabel("Receiving now").fill("");
  await page.getByRole("button", { name: "Receive goods" }).click();
  await page.waitForURL(/\/purchasing\/receipts\/[0-9a-f-]{36}$/);
  await expect(page.getByRole("heading", { level: 1, name: /^Goods Receipt GRN-/ })).toBeVisible();

  await page.goto(url("/purchasing/orders"));
  await expect(page.getByRole("table").getByText("Partially received")).toBeVisible();
});

test("receive the rest from the Goods receipts list: only the open quantities are offered", async ({
  page,
}) => {
  await page.goto(url("/purchasing/receipts"));
  await page.getByRole("link", { name: "Receive goods" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Receive goods" })).toBeVisible();
  await page.getByRole("link", { name: /^Receive goods for PO-/ }).click();

  await expect(page.getByRole("group", { name: "Tea 250 g" }).getByLabel("Receiving now")).toHaveValue("4");
  await expect(page.getByRole("group", { name: "Rice 5 kg" }).getByLabel("Receiving now")).toHaveValue("4");
  await page.getByLabel(/^Warehouse/).selectOption({ label: "Main store (WH-A)" });
  await page.getByRole("button", { name: "Receive goods" }).click();
  await page.waitForURL(/\/purchasing\/receipts\/[0-9a-f-]{36}$/);

  await page.goto(url("/purchasing/orders"));
  await expect(page.getByRole("table").getByText("Received", { exact: true })).toBeVisible();
  await page.goto(url("/purchasing/receipts/new"));
  await expect(page.getByText("No orders are waiting for goods.")).toBeVisible();
});

test("invoice the second delivery from its receipt page: nothing re-typed but the supplier's number", async ({
  page,
}) => {
  await page.goto(url("/purchasing/receipts"));
  await page.getByRole("link", { name: /^GRN-/ }).first().click(); // newest receipt: 4 tea + 4 rice
  await page.getByRole("link", { name: "Record supplier invoice" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Record supplier invoice" })).toBeVisible();
  await expect(page.getByRole("group", { name: "Tea 250 g" }).getByLabel("Quantity billed")).toHaveValue("4");
  await expect(page.getByText("Invoice total").locator("..")).toContainText("৳682.00"); // 4 × 50.50 + 4 × 120

  await expect(page.getByLabel("Arrived on")).not.toHaveValue("");
  expect(minutesFromNowInDhaka(await page.getByLabel("Arrived on").inputValue())).toBeLessThan(3); // organization clock, not UTC
  await page.getByLabel(/^Supplier's invoice number/).fill("SYL-0042");
  await page.getByLabel("Due date").fill("2030-01-31");
  await page.getByRole("button", { name: "Record invoice" }).click();
  await page.waitForURL(/\/purchasing\/invoices\/[0-9a-f-]{36}$/);
  await expect(page.getByText("Unpaid", { exact: true }).first()).toBeVisible();
  await expect(page.getByText("৳682.00").first()).toBeVisible();
});

test("pay it in two parts: the balance is pre-filled, the status follows, then no Record payment button", async ({
  page,
}) => {
  await page.goto(url("/purchasing/invoices"));
  await page.getByRole("link", { name: /^INV-/ }).first().click();
  await page.getByRole("link", { name: "Record payment" }).click();
  await expect(page.getByLabel(/^Amount paid/)).toHaveValue("682");
  expect(minutesFromNowInDhaka(await page.getByLabel("Paid on").inputValue())).toBeLessThan(3);

  await page.getByLabel(/^Amount paid/).fill("700"); // more than owed is refused before sending
  await page.getByRole("button", { name: "Record payment" }).click();
  await expect(page.getByText("At most 682 is still owed.")).toBeVisible();

  await page.getByLabel(/^Amount paid/).fill("100");
  await page.getByRole("button", { name: "Record payment" }).click();
  await page.waitForURL(/\/purchasing\/payments\/[0-9a-f-]{36}$/);

  await page.goto(url("/purchasing/invoices"));
  await page.getByRole("link", { name: /^INV-/ }).first().click();
  await expect(page.getByText("Partially paid", { exact: true }).first()).toBeVisible();
  await page.getByRole("link", { name: "Record payment" }).click();
  await expect(page.getByLabel(/^Amount paid/)).toHaveValue("582");
  await page.getByRole("button", { name: "Record payment" }).click();
  await page.waitForURL(/\/purchasing\/payments\/[0-9a-f-]{36}$/);

  await page.goto(url("/purchasing/invoices"));
  await page.getByRole("link", { name: /^INV-/ }).first().click();
  await expect(page.getByText("Paid", { exact: true }).first()).toBeVisible();
  await expect(page.getByRole("link", { name: "Record payment" })).toHaveCount(0);
});

test("Payments → Record payment lists only what is still owed — nothing now", async ({ page }) => {
  await page.goto(url("/purchasing/payments"));
  await page.getByRole("link", { name: "Record payment" }).click();
  await expect(page.getByText("Nothing is waiting to be paid.")).toBeVisible();
});

test("Invoices → New supplier invoice offers the receipts to choose from", async ({ page }) => {
  await page.goto(url("/purchasing/invoices"));
  await page.getByRole("link", { name: "New supplier invoice" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Record supplier invoice" })).toBeVisible();
  await expect(page.getByRole("link", { name: /^Record an invoice for GRN-/ }).first()).toBeVisible();
});

test("Purchase orders list: the Status filter narrows to the order and back", async ({ page }) => {
  await page.goto(url("/purchasing/orders"));
  await expect(page.getByRole("link", { name: /^PO-/ }).first()).toBeVisible();
  await page.getByLabel("Status").selectOption("DRAFT");
  await expect(page).toHaveURL(/status=DRAFT/);
  await expect(page.getByText(/No purchase orders/i)).toBeVisible();
  await page.getByLabel("Status").selectOption("RECEIVED");
  await expect(page).toHaveURL(/status=RECEIVED/);
  await expect(page.getByRole("link", { name: /^PO-/ }).first()).toBeVisible();
  await page.getByLabel("Status").selectOption("");
  await expect(page).not.toHaveURL(/status=/);
});

test("business flow: after buying, receiving, billing and paying, the stock, the supplier's statement and the books agree", async ({
  page,
}) => {
  // Stock: 10 tea (6 + 4) and 4 rice (the first delivery left it out).
  await page.goto(url("/inventory/stock"));
  await expect(page.getByRole("row", { name: new RegExp(`${teaCode}.*\\b10\\b`) })).toBeVisible();
  await expect(page.getByRole("row", { name: new RegExp(`${riceCode}.*\\b4\\b`) })).toBeVisible();

  // The supplier's statement: one invoice and two payments, and nothing owed at the end.
  await page.goto(url("/suppliers"));
  await page
    .getByRole("row", { name: new RegExp(supplierName) })
    .getByRole("link")
    .first()
    .click();
  await page.getByRole("link", { name: "Statement" }).click();
  await expect(page.getByRole("table").getByText("Supplier invoice")).toHaveCount(1);
  await expect(page.getByRole("table").getByText("Supplier payment")).toHaveCount(2);
  await expect(page.locator("tbody tr").last().locator("data").last()).toHaveAttribute("value", "0.0000");

  // The books: every posting balanced, so debits equal credits.
  await page.goto(url("/accounting/trial-balance"));
  await expect(page.getByText("Debits equal credits.")).toBeVisible();
  await expect(page.getByRole("link", { name: /Accounts Payable/ })).toBeVisible();
});

test("receipts say what is invoiced: the first receipt still can be, the second cannot (F-006)", async ({
  page,
}) => {
  await page.goto(url("/purchasing/receipts"));
  const rows = page.getByRole("link", { name: /^GRN-/ });
  await rows.first().click(); // newest: invoiced earlier in this journey
  await expect(page.getByText("Invoiced", { exact: true })).toBeVisible();
  await expect(page.getByRole("link", { name: "Record supplier invoice" })).toHaveCount(0);
  await page.goBack();
  await rows.last().click(); // the first receipt: 6 tea, not invoiced
  await expect(page.getByText("Not invoiced yet")).toBeVisible();
  await expect(page.getByRole("link", { name: "Record supplier invoice" })).toBeVisible();
  await page.getByRole("link", { name: "Record supplier invoice" }).click();
  await expect(page.getByRole("group", { name: "Tea 250 g" }).getByLabel("Quantity billed")).toHaveValue("6");
});
