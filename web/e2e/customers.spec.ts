import { expect, test } from "./support/test";
import type { Page } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Customers (W-040) through the real backend, in a fresh organization: create a lead, move it
 * through the pipeline (Qualify → Convert), the stage filter survives a refresh, the counter's phone
 * lookup finds a number typed with spaces, a taken code is refused on the field, edit and archive.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;
const row = (page: Page, code: string) => page.getByRole("row").filter({ hasText: code });

async function createCustomer(page: Page, fields: { code: string; name: string; phone?: string }) {
  await page.goto(url("/customers/new"));
  await page.getByLabel(/^Code/).fill(fields.code);
  await page.getByLabel(/^Name/).fill(fields.name);
  if (fields.phone) await page.getByLabel(/^Phone/).fill(fields.phone);
  await page.getByRole("button", { name: "Create customer" }).click();
  await page.waitForURL(/\/customers\/[0-9a-f-]{36}$/);
}

test("create a lead, qualify it, convert it", async ({ page }) => {
  await page.goto(url("/customers"));
  await expect(page.getByRole("heading", { level: 1, name: "Customers" })).toBeVisible();
  await page.getByRole("link", { name: "New customer" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "New customer" })).toBeVisible();

  await createCustomer(page, { code: "rahim", name: "Rahim Store", phone: "01711-000 001" });
  await expect(page.getByRole("heading", { level: 1, name: "Rahim Store" })).toBeVisible();
  await expect(page.getByText("01711000001")).toBeVisible();

  await page.getByRole("button", { name: "Qualify" }).click();
  await expect(page.getByRole("button", { name: "Qualify" })).toHaveCount(0);
  await expect(page.getByText("Prospect", { exact: true }).first()).toBeVisible();

  await page.getByRole("button", { name: "Convert to customer" }).click();
  await expect(page.getByRole("button", { name: "Convert to customer" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Deactivate" })).toBeVisible();
  // The conversion is dated.
  await expect(page.getByText("Became a customer").locator("..")).not.toContainText("—");
});

test("the stage filter lives in the URL and survives a refresh", async ({ page }) => {
  await createCustomer(page, { code: "karim", name: "Karim Traders" });

  await page.goto(url("/customers"));
  await expect(row(page, "RAHIM")).toBeVisible();
  await expect(row(page, "KARIM")).toBeVisible();

  await page.getByRole("navigation", { name: "Filter by stage" }).getByRole("link", { name: "Lead" }).click();
  await expect(page).toHaveURL(/stage=LEAD/);
  await expect(row(page, "KARIM")).toBeVisible();
  await expect(row(page, "RAHIM")).toHaveCount(0);

  await page.reload();
  await expect(row(page, "KARIM")).toBeVisible();
  await expect(row(page, "RAHIM")).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Lead" })).toHaveAttribute("aria-current", "page");
});

test("the phone lookup finds a number typed with spaces, and says when there is none", async ({ page }) => {
  await page.goto(url("/customers"));
  const lookup = page.getByRole("search", { name: "Find a customer by phone" });

  await lookup.getByLabel("Phone number").fill("0171 9999 999");
  await lookup.getByRole("button", { name: "Find" }).click();
  await expect(lookup.getByText("No customer with 01719999999.")).toBeVisible();

  await lookup.getByLabel("Phone number").fill("01711 000 001");
  await lookup.getByRole("button", { name: "Find" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Rahim Store" })).toBeVisible();
});

test("a taken code is refused on the field, and the typed values stay", async ({ page }) => {
  await page.goto(url("/customers/new"));
  await page.getByLabel(/^Code/).fill("RAHIM");
  await page.getByLabel(/^Name/).fill("Another Rahim");
  await page.getByRole("button", { name: "Create customer" }).click();
  await expect(page.getByText("Another customer in this organization already uses this code.")).toBeVisible();
  await expect(page.getByLabel(/^Name/)).toHaveValue("Another Rahim");
  await expect(page).toHaveURL(/\/customers\/new$/);
});

test("edit terms, then archive and activate", async ({ page }) => {
  await page.goto(url("/customers"));
  await row(page, "KARIM").getByRole("link", { name: "KARIM" }).click();
  await page.waitForURL(/\/customers\/[0-9a-f-]{36}$/);

  await page.getByRole("link", { name: "Edit" }).click();
  await expect(page.getByText("A code cannot change")).toBeVisible();
  await page.getByLabel(/^Credit limit/).fill("50000");
  await page.getByLabel(/^Payment terms/).fill("15");
  await page.getByRole("button", { name: "Save changes" }).click();
  await page.waitForURL(/\/customers\/[0-9a-f-]{36}$/);
  await expect(page.getByText("15 days")).toBeVisible();
  await expect(page.getByText("50,000.00 BDT")).toBeVisible();

  await page.getByRole("button", { name: "Archive" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Archive customer" }).click();
  await expect(page.getByText("This customer is archived")).toBeVisible();
  await expect(page.getByRole("link", { name: "Edit" })).toHaveCount(0);
  await page.getByRole("button", { name: "Activate" }).click();
  await expect(page.getByText("This customer is archived")).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Edit" })).toBeVisible();
});

test("add an address and a contact to a customer", async ({ page }) => {
  await page.goto(url("/customers"));
  await row(page, "RAHIM").getByRole("link", { name: "RAHIM" }).click();
  await page.waitForURL(/\/customers\/[0-9a-f-]{36}$/);

  await page.getByRole("button", { name: "Add address" }).click();
  await page.getByRole("dialog").getByLabel("Line 1").fill("7 Park Street");
  await page.getByRole("dialog").getByLabel("City").fill("Dhaka");
  await page.getByRole("dialog").getByRole("button", { name: "Add address" }).click();
  await expect(page.getByText("7 Park Street")).toBeVisible();

  await page.getByRole("button", { name: "Add contact" }).click();
  await page.getByRole("dialog").getByLabel(/^Name/).fill("Rahim Uddin");
  await page.getByRole("dialog").getByRole("button", { name: "Add contact" }).click();
  await expect(page.getByText("Rahim Uddin")).toBeVisible();
});
