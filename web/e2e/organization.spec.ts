import { expect, test } from "./support/test";
import type { Page } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * The Organization area (W-035 … W-037) through the real backend, in a fresh organization:
 * company details (edit → the shell shows the new name), branches (create, a taken code refused on
 * the field, edit, archive, activate) and warehouses (create, turn negative stock on).
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string; name: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase(), name: organization.name };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;
const row = (page: Page, code: string) => page.getByRole("row").filter({ hasText: code });

test("company details: edit name and timezone; the shell shows the new name", async ({ page }) => {
  await page.goto(url("/organization"));
  await expect(page.getByRole("heading", { level: 1, name: org.name })).toBeVisible();
  await expect(page.getByText("Asia/Dhaka")).toBeVisible();

  await page.getByRole("button", { name: "Edit" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Name/).fill(`${org.name} (renamed)`);
  await dialog.getByLabel(/^Legal name/).fill("Rahman Dairy Ltd");
  await dialog.getByLabel(/^Timezone/).selectOption("Asia/Dubai");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(dialog).toHaveCount(0);

  await expect(page.getByRole("heading", { level: 1, name: `${org.name} (renamed)` })).toBeVisible();
  await expect(page.getByText("Asia/Dubai")).toBeVisible();
  await expect(page.getByText("Rahman Dairy Ltd")).toBeVisible();
  // The shell's organization switcher shows the new name too.
  await expect(page.getByLabel("Organization").locator("option:checked")).toHaveText(`${org.name} (renamed)`);
});

test("branches: create, a taken code is refused, edit, archive and activate", async ({ page }) => {
  await page.goto(url("/organization/branches"));
  await expect(page.getByText("No branches you can see yet.")).toBeVisible();

  const dialog = page.getByRole("dialog");
  await page.getByRole("button", { name: "New branch" }).click();
  await dialog.getByLabel(/^Code/).fill("dhk");
  await dialog.getByLabel(/^Name/).fill("Dhaka");
  await dialog.getByLabel(/^City/).fill("Dhaka");
  await dialog.getByRole("button", { name: "Create branch" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, "DHK")).toContainText("Dhaka");

  await page.getByRole("button", { name: "New branch" }).click();
  await dialog.getByLabel(/^Code/).fill("DHK");
  await dialog.getByLabel(/^Name/).fill("Dhaka again");
  await dialog.getByRole("button", { name: "Create branch" }).click();
  await expect(dialog.getByText("Another branch in this organization already uses this code.")).toBeVisible();
  await dialog.getByRole("button", { name: "Cancel" }).click();

  await row(page, "DHK").getByRole("button", { name: "Edit DHK" }).click();
  await dialog.getByLabel(/^Street/).fill("12 Mirpur Road");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(row(page, "DHK")).toContainText("12 Mirpur Road, Dhaka");

  await row(page, "DHK").getByRole("button", { name: "Archive" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Archive branch" }).click();
  await expect(row(page, "DHK")).toContainText("Archived");
  await row(page, "DHK").getByRole("button", { name: "Activate" }).click();
  await expect(row(page, "DHK")).toContainText("Active");
});

test("warehouses: create, then allow negative stock", async ({ page }) => {
  await page.goto(url("/organization/warehouses"));
  const dialog = page.getByRole("dialog");
  await page.getByRole("button", { name: "New warehouse" }).click();
  await dialog.getByLabel(/^Code/).fill("WH-MAIN");
  await dialog.getByLabel(/^Name/).fill("Main warehouse");
  await dialog.getByLabel(/^Type/).selectOption({ label: "Cold storage" });
  await dialog.getByRole("button", { name: "Create warehouse" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, "WH-MAIN")).toContainText("Cold storage");
  await expect(row(page, "WH-MAIN")).toContainText("Not allowed");

  await row(page, "WH-MAIN").getByRole("button", { name: "Edit WH-MAIN" }).click();
  await dialog.getByLabel("Allow negative stock").check();
  await expect(dialog.getByRole("status")).toContainText("can go below zero");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(row(page, "WH-MAIN")).toContainText("Allowed");
});
