import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Inventory screens in a fresh organization. Regression for the 2026-10-10 audit: the movement
 * ledger crashed ("Something went wrong") when opened from the hub with no query string.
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

test("movement ledger and stock on hand open without a query string, before and after a location exists", async ({
  page,
}) => {
  for (const path of ["/inventory/movements", "/inventory/stock"]) {
    await page.goto(`/${org.slug}${path}`);
    await expect(page.getByText("No locations found")).toBeVisible();
  }

  await backend.createLocation(org.id, "WH-A", "Main store", "WAREHOUSE");

  await page.goto(`/${org.slug}/inventory/movements`);
  await expect(page.getByRole("heading", { level: 1, name: "Movement ledger" })).toBeVisible();
  await expect(page.getByText("No movements found")).toBeVisible();

  await page.goto(`/${org.slug}/inventory/stock`);
  await expect(page.getByRole("heading", { level: 1, name: "Stock on hand" })).toBeVisible();
});

test("malformed filters in the URL fall back to the unfiltered page instead of an error", async ({
  page,
}) => {
  await backend.createLocation(org.id, "WH-B", "Second store", "WAREHOUSE").catch(() => undefined);
  await page.goto(`/${org.slug}/inventory/movements?reasonCode=NOT_A_REASON&from=`);
  await expect(page.getByRole("heading", { level: 1, name: "Movement ledger" })).toBeVisible();
  await page.goto(`/${org.slug}/inventory/stock?includeEmpty=maybe`);
  await expect(page.getByRole("heading", { level: 1, name: "Stock on hand" })).toBeVisible();
});
