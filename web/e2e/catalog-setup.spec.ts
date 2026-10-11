import { expect, test } from "./support/test";
import type { Page } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Catalog setup (W-038, W-039) through the real backend: the hub, categories (create, a taken code,
 * rename, archive → no longer offered to products, activate), units (create → offered to products,
 * rename) and tax codes (create with a validated rate). Runs in its own organization; units and tax
 * codes are global, so their codes are unique per run.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const categoryCode = uniqueCode("CAT");
const unitCode = uniqueCode("U");
const taxCode = uniqueCode("TX");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Setup ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;
const row = (page: Page, code: string) => page.getByRole("row").filter({ hasText: code });

test("the Catalog setup hub links the three lists", async ({ page }) => {
  await page.goto(url("/catalog"));
  await expect(page.getByRole("heading", { level: 1, name: "Catalog setup" })).toBeVisible();
  for (const name of ["Categories", "Units of measure", "Tax codes"]) {
    await expect(page.getByRole("link", { name: new RegExp(name) })).toBeVisible();
  }
});

test("categories: create, a taken code is refused on the field, rename", async ({ page }) => {
  await page.goto(url("/catalog/categories"));
  await expect(page.getByText("No categories yet.")).toBeVisible();

  await page.getByRole("button", { name: "New category" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Code/).fill(categoryCode);
  await dialog.getByLabel(/^Name/).fill("Frozen food");
  await dialog.getByRole("button", { name: "Create category" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, categoryCode)).toContainText("Frozen food");

  await page.getByRole("button", { name: "New category" }).click();
  await dialog.getByLabel(/^Code/).fill(categoryCode.toLowerCase()); // the backend upper-cases: same code
  await dialog.getByLabel(/^Name/).fill("Duplicate");
  await dialog.getByRole("button", { name: "Create category" }).click();
  await expect(
    dialog.getByText("Another category in this organization already uses this code."),
  ).toBeVisible();
  await expect(dialog.getByLabel(/^Code/)).toBeFocused();
  await dialog.getByRole("button", { name: "Cancel" }).click();

  await row(page, categoryCode)
    .getByRole("button", { name: `Edit ${categoryCode}` })
    .click();
  await dialog.getByLabel(/^Name/).fill("Frozen");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(row(page, categoryCode)).toContainText("Frozen");
  await expect(row(page, categoryCode)).not.toContainText("Frozen food");
});

test("units: a new unit is offered on products; rename", async ({ page }) => {
  await page.goto(url("/catalog/units"));
  await page.getByRole("button", { name: "New unit" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Code/).fill(unitCode);
  await dialog.getByLabel(/^Name/).fill("Test crate");
  await dialog.getByRole("button", { name: "Create unit" }).click();
  await expect(dialog).toHaveCount(0);

  await page.goto(url("/catalog/products/new"));
  await expect(page.getByLabel(/^Base unit/).locator("option", { hasText: `(${unitCode})` })).toHaveCount(1);

  await page.goto(url("/catalog/units"));
  // Units are shared by every organization: load the page that holds ours. Wait for the first rows
  // before looking — an empty table that has not rendered yet is not "our unit is on another page".
  await expect(page.getByRole("row").nth(1)).toBeVisible();
  const loadMore = page.getByRole("button", { name: "Load more units" });
  while ((await row(page, unitCode).count()) === 0 && (await loadMore.count()) > 0) {
    await loadMore.click();
    await page.waitForLoadState("networkidle");
  }
  await expect(row(page, unitCode)).toBeVisible();
  await row(page, unitCode)
    .getByRole("button", { name: `Edit ${unitCode}` })
    .click();
  await dialog.getByLabel(/^Name/).fill("Test crate (24)");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(row(page, unitCode)).toContainText("Test crate (24)");
});

test("an archived category is no longer offered on products; activate brings it back", async ({ page }) => {
  await page.goto(url("/catalog/categories"));
  await row(page, categoryCode).getByRole("button", { name: "Archive" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Archive category" }).click();
  await expect(row(page, categoryCode)).toContainText("Archived");

  await page.goto(url("/catalog/products/new"));
  await expect(page.getByLabel(/^Category/).locator("option", { hasText: "Frozen" })).toHaveCount(0);

  await page.goto(url("/catalog/categories"));
  await row(page, categoryCode).getByRole("button", { name: "Activate" }).click();
  await expect(row(page, categoryCode)).toContainText("Active");
});

test("tax codes: the rate is validated, and the page says no tax is calculated yet", async ({ page }) => {
  await page.goto(url("/catalog/tax-codes"));
  await expect(page.getByText(/No tax is calculated on orders or invoices yet/)).toBeVisible();

  await page.getByRole("button", { name: "New tax code" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Code/).fill(taxCode);
  await dialog.getByLabel(/^Name/).fill("Test VAT");
  await dialog.getByLabel(/^Rate/).fill("150");
  await dialog.getByRole("button", { name: "Create tax code" }).click();
  await expect(dialog.getByText("A percentage from 0 to 100, at most 2 decimals.")).toBeVisible();

  await dialog.getByLabel(/^Rate/).fill("7.5");
  await dialog.getByRole("button", { name: "Create tax code" }).click();
  await expect(dialog).toHaveCount(0);
  while ((await row(page, taxCode).count()) === 0) {
    await page.getByRole("button", { name: "Load more tax codes" }).click();
  }
  await expect(row(page, taxCode)).toContainText("7.5%");
});
