import { expect, test } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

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
  await expect(page.getByText("Partially received")).toBeVisible();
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
  await expect(page.getByText("Received", { exact: true })).toBeVisible();
  await page.goto(url("/purchasing/receipts/new"));
  await expect(page.getByText("No orders are waiting for goods.")).toBeVisible();
});
