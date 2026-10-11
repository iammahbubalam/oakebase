import { expect, test } from "./support/test";
import type { Page } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * The Products reference feature through the real proxy, cookies and backend (W-034): list and load
 * more, create (a backend field error first), detail, edit, a concurrent edit (412), archive and
 * activate. The run owns its data: a fresh organization, unit and 60 products, all with unique codes.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
let unitLabel: string;
const existingCode = uniqueCode("EX");
const newCode = uniqueCode("NEW");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Traders ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const unitCode = uniqueCode("U");
  const unit = await backend.createUom(organization.id, unitCode, `Unit ${unitCode}`);
  unitLabel = `${unit.name} (${unit.code})`;
  // 60 products: more than one page (50), so "Load more" has something to load.
  await backend.createProduct(organization.id, {
    code: existingCode,
    name: "Existing product",
    baseUomId: unit.id,
  });
  for (let i = 1; i < 60; i++) {
    const n = String(i).padStart(2, "0");
    await backend.createProduct(organization.id, {
      code: `${existingCode.slice(0, 16)}-${n}`,
      name: `Bulk ${n}`,
      baseUomId: unit.id,
    });
  }
});

test.afterAll(async () => {
  await backend?.dispose();
});

const productsUrl = () => `/${org.slug}/catalog/products`;
const rows = (page: Page) => page.getByRole("table").locator("tbody tr");

test("the list shows the first page from the server and loads the rest on request", async ({ page }) => {
  const browserListCalls: string[] = [];
  page.on("request", (r) => {
    if (r.url().includes("/api/backend/api/v1/products?")) browserListCalls.push(r.url());
  });

  await page.goto(productsUrl());
  await expect(rows(page)).toHaveCount(50);
  expect(browserListCalls, "page 1 comes from the server render, not the browser").toHaveLength(0);

  await page.getByRole("button", { name: "Load more products" }).click();
  await expect(rows(page)).toHaveCount(60);
  await expect(page.getByRole("button", { name: /Load more/ })).toHaveCount(0);
  expect(browserListCalls).toHaveLength(1);
});

test("search narrows the list and survives a reload", async ({ page }) => {
  await page.goto(productsUrl());
  await page.getByRole("searchbox", { name: /Search products/ }).fill("Existing");
  await expect(page).toHaveURL(/\?q=Existing/);
  await expect(rows(page)).toHaveCount(1);
  await page.reload();
  await expect(rows(page)).toHaveCount(1);
  await expect(page.getByRole("searchbox", { name: /Search products/ })).toHaveValue("Existing");
});

test("create: a code already in use is refused on the Code field, then the product is saved", async ({
  page,
}) => {
  await page.goto(productsUrl());
  await page.getByRole("link", { name: "New product" }).click();
  await expect(page.getByRole("heading", { name: "New product" })).toBeVisible();

  await page.getByLabel(/^Code/).fill(existingCode);
  await page.getByLabel(/^Name/).fill("Mango Lassi 500 ml");
  await page.getByLabel(/^Base unit/).selectOption({ label: unitLabel });
  await page.getByRole("button", { name: "Create product" }).click();

  const code = page.getByLabel(/^Code/);
  await expect(page.getByText("Another product in this organization already uses this code.")).toBeVisible();
  await expect(code).toBeFocused();
  await expect(code).toHaveAttribute("aria-invalid", "true");

  await code.fill(newCode);
  await page.getByLabel("Batch tracked").check();
  await page.getByRole("button", { name: "Create product" }).click();
  await expect(page.getByText("A batch-tracked product needs a shelf life.")).toBeVisible();

  await page.getByLabel(/^Shelf life/).fill("5");
  await page.getByRole("button", { name: "Create product" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Mango Lassi 500 ml" })).toBeVisible();
  await expect(page.getByText("5 days")).toBeVisible();
});

test("edit saves, and never clears a field it did not show", async ({ page }) => {
  await openProduct(page, newCode);
  await page.getByRole("link", { name: "Edit" }).click();
  await page.getByLabel(/^Name/).fill("Mango Lassi 500 ml (renamed)");
  await page.getByRole("button", { name: "Save changes" }).click();

  await expect(page.getByRole("heading", { level: 1, name: "Mango Lassi 500 ml (renamed)" })).toBeVisible();
  await expect(page.getByText("5 days")).toBeVisible(); // shelf life survived the PUT
});

test("a concurrent edit is refused with the user's input kept", async ({ page, context }) => {
  await openProduct(page, newCode);
  const editUrl = `${page.url()}/edit`;
  const other = await context.newPage();
  await page.goto(editUrl);
  await other.goto(editUrl);

  await page.getByLabel(/^Name/).fill("Saved first");
  await page.getByRole("button", { name: "Save changes" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Saved first" })).toBeVisible();

  await other.getByLabel("Brand").fill("Milk Vita");
  await other.getByRole("button", { name: "Save changes" }).click();
  await expect(
    other.getByRole("alert").filter({ hasText: "Someone else changed this product" }),
  ).toBeVisible();
  await expect(other.getByLabel("Brand")).toHaveValue("Milk Vita");

  await other.getByRole("button", { name: "Reload" }).click();
  await expect(other.getByLabel(/^Name/)).toHaveValue("Saved first");
  await other.close();
});

test("archive asks first, then only Activate is offered; activate restores it", async ({ page }) => {
  await openProduct(page, newCode);
  await page.getByRole("button", { name: "Archive" }).click();

  const dialog = page.getByRole("alertdialog");
  await expect(dialog).toContainText(`Archive ${newCode}?`);
  await expect(dialog.getByRole("button", { name: "Cancel" })).toBeFocused();
  await dialog.getByRole("button", { name: "Archive product" }).click();

  await expect(page.getByRole("status").filter({ hasText: "archived" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Edit" })).toHaveCount(0);

  await page.getByRole("button", { name: "Activate" }).click();
  await expect(page.getByRole("link", { name: "Edit" })).toBeVisible();
  await expect(page.getByRole("status").filter({ hasText: "archived" })).toHaveCount(0);
});

test("a product id that does not exist is 'not found or not available'", async ({ page }) => {
  await page.goto(`${productsUrl()}/0192a000-0000-7000-8000-000000000001`);
  await expect(page.getByText("Not found, or not available to you.")).toBeVisible();
});

async function openProduct(page: Page, code: string) {
  await page.goto(`${productsUrl()}?q=${encodeURIComponent(code)}`);
  await page.getByRole("link", { name: code, exact: true }).click();
  await expect(page).toHaveURL(/\/catalog\/products\/[0-9a-f-]{36}$/);
  await expect(page.getByText(code, { exact: true }).first()).toBeVisible();
}
