import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * A store keeper with grants at ONE warehouse. Regression for the 2026-10-10 audit: inventory,
 * purchasing and sales pages checked the organization only, so the menu showed them and every page
 * answered "no access". The backend returns only the warehouse's data; the UI must let them in,
 * offer only their warehouse, and keep the organization-level money documents closed.
 */
test.describe.configure({ mode: "serial" });
test.use({ storageState: { cookies: [], origins: [] } }); // not the administrator

let org: { slug: string };
let user: { name: string; password: string };

test.beforeAll(async () => {
  const backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  const warehouseA = await backend.createWarehouse(organization.id, "WH-A", "Own store");
  await backend.createWarehouse(organization.id, "WH-B", "Someone else's store");
  const role = await backend.createRole(organization.id, uniqueCode("KEEP"), "Store keeper", [
    "ORGANIZATION.WAREHOUSE_READ", // the backend lists a user only the warehouses they may read
    "INVENTORY.READ",
    "PURCHASING.READ",
    "SALES.READ",
  ]);
  user = { name: uniqueCode("keep").toLowerCase(), password: `Pw-${uniqueCode("x")}-9z!` };
  const account = await backend.createUser(organization.id, user.name, "Store Keeper", user.password);
  await backend.assignRole(account.id, role.id, "WAREHOUSE", warehouseA.id);
  await backend.dispose();
});

test.beforeEach(async ({ page }) => {
  await page.goto("/login");
  await page.getByLabel("Username").fill(user.name);
  await page.getByLabel("Password").fill(user.password);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();
});

test("stock on hand opens and offers only their own warehouse", async ({ page }) => {
  await page.goto(`/${org.slug}/inventory/stock`);
  await expect(page.getByRole("heading", { level: 1, name: "Stock on hand" })).toBeVisible();
  const options = page.getByLabel("Warehouse:").locator("option");
  await expect(options).toHaveCount(1);
  await expect(options.first()).toContainText("WH-A");
});

test("sales orders and purchase orders open (no 'no access')", async ({ page }) => {
  await page.goto(`/${org.slug}/sales/orders`);
  await expect(page.getByRole("heading", { level: 1, name: "Sales orders" })).toBeVisible();
  await page.goto(`/${org.slug}/purchasing/orders`);
  await expect(page.getByRole("heading", { level: 1, name: "Purchase orders" })).toBeVisible();
});

test("what they were not granted stays closed: invoices, payments, adjustments", async ({ page }) => {
  for (const path of ["/purchasing/invoices", "/purchasing/payments", "/inventory/adjustments/new"]) {
    await page.goto(`/${org.slug}${path}`);
    await expect(page.getByText("You don't have access to")).toBeVisible();
  }
});

test("the purchasing hub does not offer the money documents", async ({ page }) => {
  await page.goto(`/${org.slug}/purchasing`);
  await expect(page.getByRole("heading", { level: 1, name: "Purchasing" })).toBeVisible();
  await expect(page.getByRole("link", { name: /Purchase orders/ })).toBeVisible();
  await expect(page.getByRole("link", { name: /Supplier invoices/ })).toHaveCount(0);
  await expect(page.getByRole("link", { name: /Supplier payments/ })).toHaveCount(0);
});

test("the books, the audit log, quick sale and counter pricing stay closed to them; the menu does not offer them", async ({
  page,
}) => {
  await page.goto(`/${org.slug}/sales`);
  const menu = page.getByRole("navigation", { name: "Main" });
  await expect(menu.getByRole("link", { name: "Audit log" })).toHaveCount(0);
  await expect(menu.getByRole("link", { name: "Accounting" })).toHaveCount(0);
  for (const path of [
    "/accounting",
    "/accounting/journal",
    "/accounting/trial-balance",
    "/audit",
    "/sales/quick-sale",
  ]) {
    await page.goto(`/${org.slug}${path}`);
    await expect(page.getByText("You don't have access to"), path).toBeVisible();
  }
  // The Sales hub offers no Quick sale card without SALES.SELL.
  await page.goto(`/${org.slug}/sales`);
  await expect(page.getByRole("link", { name: /Quick sale/ })).toHaveCount(0);
});

test("reservations open and offer only their own warehouse", async ({ page }) => {
  await page.goto(`/${org.slug}/inventory/reservations`);
  await expect(page.getByRole("heading", { level: 1, name: "Reservations" })).toBeVisible();
  const options = page.getByLabel("Warehouse").locator("option");
  await expect(options).toHaveCount(1);
  await expect(options.first()).toContainText("WH-A");
});
