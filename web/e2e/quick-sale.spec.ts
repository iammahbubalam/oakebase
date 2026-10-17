import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/** The counter: sell in one step. Real backend, own organization with stock and a price. */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
const milk = uniqueCode("MILK");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  const shop = await backend.createLocation(organization.id, "SH-A", "Main store");
  await backend.createCustomer(organization.id, uniqueCode("C"), "Seagull Hotel");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Litre");
  const product = await backend.createProduct(organization.id, {
    code: milk,
    name: "Fresh milk",
    baseUomId: uom.id,
  });
  await backend.setProductPrice(organization.id, product.id, "75");
  await backend.addStock(shop.id, product.id, "100", "40");
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("a walk-in buys 2 litres and pays cash: one press, four documents, links to each", async ({ page }) => {
  await page.goto(url("/sales"));
  await page.getByRole("link", { name: /Quick sale/ }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Quick sale" })).toBeVisible();

  await page.getByLabel("New customer").check();
  await page.getByLabel(/^Name/).fill("Walk-in Rahim");
  await page.getByLabel(/^Phone/).fill("01711000555");
  const line = page.getByRole("group", { name: "Line 1" });
  await line.getByRole("combobox", { name: "Product" }).fill(milk);
  await expect(line.getByLabel("Unit price")).toHaveValue("75"); // the list price
  await line.getByLabel("Quantity").fill("2");
  await expect(page.getByText("Paid now", { exact: true })).toBeVisible();
  await expect(page.locator("data[value='150.0000']").first()).toBeVisible();

  await page.getByRole("button", { name: "Record sale" }).click();
  await expect(page.getByRole("heading", { name: "Sale recorded" })).toBeVisible();
  for (const prefix of ["SO-", "DLV-", "SINV-", "RCT-"]) {
    await expect(page.getByRole("link", { name: new RegExp(`^${prefix}`) })).toBeVisible();
  }
  // The invoice is Paid.
  await page.getByRole("link", { name: /^SINV-/ }).click();
  await expect(page.getByText("Paid", { exact: true }).first()).toBeVisible();
});

test("an existing customer, part paid: the rest stays on the invoice", async ({ page }) => {
  await page.goto(url("/sales/quick-sale"));
  await page.waitForLoadState("networkidle");
  await page.getByRole("combobox", { name: /^Customer/ }).fill("Seagull Hotel");
  const line = page.getByRole("group", { name: "Line 1" });
  await line.getByRole("combobox", { name: "Product" }).fill(milk);
  await expect(line.getByLabel("Unit price")).toHaveValue("75");
  await line.getByLabel("Quantity").fill("4");
  await page.getByLabel("Part paid now").check();
  await page.getByLabel(/^Amount paid now/).fill("100");
  await page.getByRole("button", { name: "Record sale" }).click();
  await expect(page.getByRole("heading", { name: "Sale recorded" })).toBeVisible();
  await page.getByRole("link", { name: /^SINV-/ }).click();
  await expect(page.getByText("Partially paid", { exact: true }).first()).toBeVisible();
});

test("more than the stock is refused on the products, and nothing is created", async ({ page }) => {
  await page.goto(url("/sales/quick-sale"));
  await page.waitForLoadState("networkidle");
  await page.getByRole("combobox", { name: /^Customer/ }).fill("Seagull Hotel");
  const line = page.getByRole("group", { name: "Line 1" });
  await line.getByRole("combobox", { name: "Product" }).fill(milk);
  await expect(line.getByLabel("Unit price")).toHaveValue("75");
  await line.getByLabel("Quantity").fill("100000");
  await page.getByLabel("Not paid yet (on account)").check();
  await page.getByRole("button", { name: "Record sale" }).click();
  await expect(page.getByText(/not enough stock/i)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Sale recorded" })).toHaveCount(0);
  await expect(line.getByLabel("Quantity")).toHaveValue("100000"); // kept
});

test("the sales orders list offers Quick sale next to New sales order", async ({ page }) => {
  await page.goto(url("/sales/orders"));
  await expect(page.getByRole("link", { name: "Quick sale" })).toBeVisible();
  await expect(page.getByRole("link", { name: "New sales order" })).toBeVisible();
});
