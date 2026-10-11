import { expect, test } from "./support/test";
import type { Page } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Suppliers through the real backend, in a fresh organization: create, a taken code is refused on the
 * field, search, edit terms, add and remove a contact and an address, archive and activate.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const code = uniqueCode("SUP");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const orgCode = uniqueCode("E2E");
  const organization = await backend.createOrganization(orgCode, `E2E Org ${orgCode}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

async function createSupplier(page: Page, fields: { code: string; name: string }) {
  await page.goto(url("/suppliers/new"));
  await page.getByLabel(/^Code/).fill(fields.code);
  await page.getByLabel(/^Name/).fill(fields.name);
  await page.getByRole("button", { name: "Create supplier" }).click();
  await page.waitForURL(/\/suppliers\/[0-9a-f-]{36}$/);
}

test("create a supplier from the list; a taken code is refused on the field and the typed values stay", async ({
  page,
}) => {
  await page.goto(url("/suppliers"));
  await expect(page.getByRole("heading", { level: 1, name: "Suppliers" })).toBeVisible();
  await page.getByRole("link", { name: "New supplier" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "New supplier" })).toBeVisible();
  await createSupplier(page, { code, name: "Green Dairy Farm" });
  await expect(page.getByRole("heading", { level: 1, name: "Green Dairy Farm" })).toBeVisible();

  await page.goto(url("/suppliers/new"));
  await page.getByLabel(/^Code/).fill(code);
  await page.getByLabel(/^Name/).fill("Another Farm");
  await page.getByRole("button", { name: "Create supplier" }).click();
  await expect(page.getByText(/already uses this code/)).toBeVisible();
  await expect(page.getByLabel(/^Name/)).toHaveValue("Another Farm");
  await expect(page).toHaveURL(/\/suppliers\/new$/);
});

test("the list finds a supplier by name", async ({ page }) => {
  await createSupplier(page, { code: uniqueCode("SUP"), name: "Sunrise Packaging" });
  await page.goto(url("/suppliers"));
  await page.getByRole("searchbox", { name: "Search suppliers by code or name" }).fill("Sunrise");
  await expect(page.getByRole("table").getByText("Sunrise Packaging")).toBeVisible();
  await expect(page.getByRole("table").getByText("Green Dairy Farm")).toHaveCount(0);
});

test("edit the terms, add and remove a contact and an address", async ({ page }) => {
  await page.goto(url("/suppliers"));
  await page.getByRole("table").getByRole("link", { name: code }).click();
  await page.waitForURL(/\/suppliers\/[0-9a-f-]{36}$/);

  await page.getByRole("link", { name: "Edit" }).click();
  await page.getByLabel(/^Payment terms/).fill("21");
  await page.getByRole("button", { name: "Save changes" }).click();
  await page.waitForURL(/\/suppliers\/[0-9a-f-]{36}$/);
  await expect(page.getByText("21 days")).toBeVisible();

  await page.getByRole("button", { name: "Add contact" }).click();
  await page.getByRole("dialog").getByLabel(/^Name/).fill("Hasan Ali");
  await page
    .getByRole("dialog")
    .getByLabel(/^Phone/)
    .fill("01711000002");
  await page.getByRole("dialog").getByRole("button", { name: "Add contact" }).click();
  await expect(page.getByText("Hasan Ali")).toBeVisible();

  await page.getByRole("button", { name: "Add address" }).click();
  await page.getByRole("dialog").getByLabel("Line 1").fill("12 Mill Road");
  await page.getByRole("dialog").getByLabel("City").fill("Savar");
  await page.getByRole("dialog").getByRole("button", { name: "Add address" }).click();
  await expect(page.getByText("12 Mill Road")).toBeVisible();

  await page.getByRole("button", { name: "Delete contact" }).click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: /Delete/ })
    .click();
  await expect(page.getByText("Hasan Ali")).toHaveCount(0);
});

test("archive and activate", async ({ page }) => {
  await page.goto(url("/suppliers"));
  await page.getByRole("table").getByRole("link", { name: code }).click();
  await page.waitForURL(/\/suppliers\/[0-9a-f-]{36}$/);
  await page.getByRole("button", { name: "Archive" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Archive supplier" }).click();
  await expect(page.getByRole("link", { name: "Edit" })).toHaveCount(0);
  await page.getByRole("button", { name: "Activate" }).click();
  await expect(page.getByRole("link", { name: "Edit" })).toBeVisible();
});
