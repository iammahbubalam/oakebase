import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/** A customer's own prices: set one, see it as current, correct it with a later one, and see the refusal for a duplicate moment. */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
const milk = uniqueCode("MILK");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  await backend.createCustomer(organization.id, uniqueCode("C"), "Seagull Hotel");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Litre");
  await backend.createProduct(organization.id, { code: milk, name: "Fresh milk", baseUomId: uom.id });
});

test.afterAll(async () => {
  await backend?.dispose();
});

async function openPrices(page: import("@playwright/test").Page) {
  await page.goto(`/${org.slug}/customers`);
  await page
    .getByRole("row", { name: /Seagull Hotel/ })
    .getByRole("link")
    .click();
  await page.getByRole("link", { name: "Prices" }).click();
  await expect(page.getByRole("heading", { level: 1, name: /Prices: Seagull Hotel/ })).toBeVisible();
}

test("no prices yet: the page says the customer pays the list price", async ({ page }) => {
  await openPrices(page);
  await expect(page.getByText("No special prices yet")).toBeVisible();
});

test("set a price: it appears as Current, and the form is empty again", async ({ page }) => {
  await openPrices(page);
  await page.getByRole("combobox", { name: /^Product/ }).fill(milk);
  await page.getByLabel(/^Price/).fill("68.5");
  await page.getByLabel(/^Starts/).fill("2020-01-01T09:00");
  await page.getByRole("button", { name: "Save price" }).click();
  await expect(page.getByText("Price saved")).toBeVisible();
  await expect(page.getByRole("row", { name: /Fresh milk/ })).toContainText("Current");
  await expect(page.getByLabel(/^Price/)).toHaveValue("");
});

test("the same product from the same moment is refused with the reason; a later one supersedes", async ({
  page,
}) => {
  await openPrices(page);
  await page.getByRole("combobox", { name: /^Product/ }).fill(milk);
  await page.getByLabel(/^Price/).fill("70");
  await page.getByLabel(/^Starts/).fill("2020-01-01T09:00");
  await page.getByRole("button", { name: "Save price" }).click();
  await expect(page.getByText(/Prices are never edited/)).toBeVisible();

  await page.getByLabel(/^Starts/).fill("2021-01-01T09:00");
  await page.getByRole("button", { name: "Save price" }).click();
  await expect(page.getByText("Price saved")).toBeVisible();
  await expect(page.getByRole("row", { name: /Superseded/ })).toHaveCount(1);
  await expect(page.getByRole("row", { name: /Current/ })).toHaveCount(1);
});
