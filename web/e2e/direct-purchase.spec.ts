import { expect, test } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/** Goods bought and received at once: the form, the live total, the recorded document, the list. */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
const teaCode = uniqueCode("TEA");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  await backend.createBranch(organization.id, "HQ", "Head office");
  await backend.createWarehouse(organization.id, "WH-A", "Main store");
  await backend.createSupplier(organization.id, uniqueCode("SUP"), "Farmer Cart");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Pack");
  await backend.createProduct(organization.id, { code: teaCode, name: "Tea 250 g", baseUomId: uom.id });
});

test.afterAll(async () => {
  await backend?.dispose();
});

test("record a direct purchase: type the supplier and product, see the exact total, land on the document", async ({
  page,
}) => {
  await page.goto(`/${org.slug}/purchasing/direct`);
  await page
    .getByRole("link", { name: /Record direct purchase|New direct purchase/ })
    .first()
    .click();
  await expect(page.getByRole("heading", { level: 1, name: "Record direct purchase" })).toBeVisible();

  // Nothing but the supplier and the product are chosen by hand: the only branch and warehouse are preselected.
  await page.getByRole("combobox", { name: /^Supplier/ }).fill("Farmer Cart");
  const line = page.getByRole("group", { name: "Line 1" });
  await line.getByRole("combobox", { name: "Product" }).fill(teaCode);
  await line.getByLabel("Quantity").fill("3");
  await line.getByLabel("Unit cost").fill("0.1");
  await expect(page.getByText("Purchase total")).toBeVisible();
  await expect(page.locator("data[value='0.3000']").first()).toBeVisible();

  await page.getByRole("button", { name: "Record direct purchase" }).click();
  await expect(page.getByText("Direct purchase recorded")).toBeVisible();
  await expect(page).toHaveURL(/\/purchasing\/direct\/[0-9a-f-]{36}$/);
  await expect(page.getByText("Farmer Cart").first()).toBeVisible();
});

test("an empty purchase is refused on the form, with the reason", async ({ page }) => {
  await page.goto(`/${org.slug}/purchasing/direct/new`);
  await page.getByRole("button", { name: "Record direct purchase" }).click();
  await expect(page.getByText("Choose the supplier.")).toBeVisible();
  await expect(page.getByText("Choose a product.")).toBeVisible();
});
