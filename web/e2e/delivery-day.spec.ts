import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * The delivery day of a hand-made order (B-012), through the real backend: the order says which day it is for, the day shows on
 * the order and in the list, and a day the server refuses is said at the day field — the form never clamps or moves it.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const milk = uniqueCode("MLK");

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const inDays = (days: number) => {
  const d = new Date(Date.now() + days * 86_400_000);
  return {
    input: d.toISOString().slice(0, 10),
    shown: `${d.getUTCDate()} ${MONTHS[d.getUTCMonth()]} ${d.getUTCFullYear()}`,
  };
};

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  await backend.createLocation(org.id, "SH-A", "Main store");
  await backend.createCustomer(org.id, uniqueCode("C"), "Seagull Hotel");
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const product = await backend.createProduct(org.id, { code: milk, name: "Fresh milk", baseUomId: uom.id });
  await backend.setProductPrice(org.id, product.id, "75");
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

async function fillOrder(page: import("@playwright/test").Page, day: string) {
  await page.goto(url("/sales/orders/new"));
  await page.waitForLoadState("networkidle");
  await page.getByRole("combobox", { name: /^Customer/ }).fill("Seagull Hotel");
  const line = page.getByRole("group", { name: "Line 1" });
  await line.getByRole("combobox", { name: "Product" }).fill(milk);
  await expect(page.getByRole("combobox", { name: /^Customer/ })).toHaveValue(/Seagull Hotel \(/); // chosen on leaving the box
  await expect(line.getByLabel("Unit price")).toHaveValue("75");
  await line.getByLabel("Quantity").fill("3");
  await page.getByLabel("Delivery day").fill(day);
}

test("an order for a later day shows that day on the order and in the list", async ({ page }) => {
  const day = inDays(2);
  await fillOrder(page, day.input);
  await page.getByRole("button", { name: "Save draft" }).click();
  await expect(page).toHaveURL(/\/sales\/orders\/[0-9a-f-]{36}$/);
  await expect(page.getByText("Delivery day")).toBeVisible();
  await expect(page.getByText(day.shown)).toBeVisible();

  await page.goto(url("/sales/orders"));
  await expect(page.getByRole("columnheader", { name: "Delivery day" })).toBeVisible();
  await expect(page.getByRole("row", { name: /SO-/ }).getByText(day.shown)).toBeVisible();
});

test("a delivery day the server refuses is said at the day field, and nothing is saved", async ({ page }) => {
  await fillOrder(page, "2020-01-01");
  await page.getByRole("button", { name: "Save draft" }).click();
  await expect(page.getByText(/cannot be before the day the order is taken/)).toBeVisible();
  await expect(page).toHaveURL(/\/sales\/orders\/new/);
  await expect(page.getByLabel("Delivery day")).toHaveValue("2020-01-01"); // kept, not corrected
});
