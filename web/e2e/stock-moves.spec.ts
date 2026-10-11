import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * The stock writes through the UI (audit 2026-10-11 H-2): bring opening stock in with an adjustment, move part of it to
 * the second warehouse with a transfer, and see the movements and the balance per warehouse.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
const productCode = uniqueCode("OIL");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  await backend.createWarehouse(organization.id, "WH-A", "Main store");
  await backend.createWarehouse(organization.id, "WH-B", "Branch store");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Litre");
  await backend.createProduct(organization.id, { code: productCode, name: "Mustard oil", baseUomId: uom.id });
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("an adjustment needs the product chosen (none is pre-selected), then brings opening stock in", async ({
  page,
}) => {
  await page.goto(url("/inventory/adjustments/new"));
  await page.getByLabel(/^Quantity/).fill("20");
  await page.getByLabel(/^Unit cost/).fill("150");
  await page.getByRole("button", { name: "Record adjustment" }).click();
  await expect(page.getByText("Select a product.")).toBeVisible();

  await page.getByLabel(/^Product/).selectOption({ label: `Mustard oil (${productCode})` });
  await page.getByRole("button", { name: "Record adjustment" }).click();
  await expect(page.getByText("Stock adjustment recorded")).toBeVisible();
});

test("a transfer moves part of it; the ledger shows both sides and each warehouse its own balance", async ({
  page,
}) => {
  await page.goto(url("/inventory/transfers/new"));
  await page.getByLabel(/^Source warehouse/).selectOption({ label: "Main store (WH-A)" });
  await page.getByLabel(/^Destination warehouse/).selectOption({ label: "Branch store (WH-B)" });
  await page.getByLabel(/^Product/).selectOption({ label: `Mustard oil (${productCode})` });
  await page.getByLabel(/^Quantity/).fill("30");
  await page.getByRole("button", { name: "Record transfer" }).click();
  await expect(page.getByText(/Insufficient stock/)).toBeVisible(); // only 20 there

  await page.getByLabel(/^Quantity/).fill("8");
  await page.getByRole("button", { name: "Record transfer" }).click();
  await expect(page.getByText("Stock transfer recorded")).toBeVisible();

  await page.goto(url("/inventory/movements"));
  const table = page.getByRole("table");
  await expect(table.getByText(productCode).first()).toBeVisible();
  expect(await table.getByRole("row").filter({ hasText: productCode }).count()).toBeGreaterThanOrEqual(2); // this warehouse: +20 in, −8 out

  await page.goto(url("/inventory/stock"));
  await expect(page.getByRole("row", { name: new RegExp(`${productCode}.*\\b12\\b`) })).toBeVisible();
});
