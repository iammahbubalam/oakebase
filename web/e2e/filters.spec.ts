import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Dates and ids in a URL or a filter bar never break a page (audit 2026-10-11, H-1). Real backend, own
 * organization: a movement exists, so "inside the range" and "outside the range" can both be asserted.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
let supplierId: string;
const teaCode = uniqueCode("TEA");
const ghee = uniqueCode("GHEE");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  const warehouse = await backend.createWarehouse(organization.id, "WH-A", "Main store");
  await backend.createCustomer(organization.id, uniqueCode("C"), "Seagull Hotel");
  supplierId = (await backend.createSupplier(organization.id, uniqueCode("SUP"), "Sylhet Tea Estates")).id;
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Pack");
  const tea = await backend.createProduct(organization.id, {
    code: teaCode,
    name: "Tea 250 g",
    baseUomId: uom.id,
  });
  await backend.createProduct(organization.id, { code: ghee, name: "Ghee 500 g", baseUomId: uom.id });
  await backend.addStock(warehouse.id, tea.id, "10", "40");
});

test.afterAll(async () => {
  await backend?.dispose();
});

const ledger = (query = "") => `/${org.slug}/inventory/movements${query}`;

test("movement ledger: a date range around the movement lists it; a range outside says nothing matches — no error", async ({
  page,
}) => {
  await page.goto(ledger());
  await expect(page.getByText(teaCode)).toBeVisible();

  await page.getByLabel("From date").fill("2000-01-01");
  await expect(page).toHaveURL(/from=2000-01-01/);
  await page.getByLabel("To date").fill("2099-12-31");
  await expect(page).toHaveURL(/to=2099-12-31/);
  await expect(page.getByText(teaCode)).toBeVisible();

  await page.getByLabel("From date").fill("2098-01-01");
  await expect(page.getByText("No movements found")).toBeVisible();
  await expect(page.getByText(/not accepted|VALIDATION_FAILED/)).toHaveCount(0);
  // The filter bar is still there, so the filter can be undone.
  await page.getByRole("button", { name: "Clear dates" }).click();
  await expect(page.getByText(teaCode)).toBeVisible();
});

test("movement ledger: the product box filters by code and an unrelated product shows nothing", async ({
  page,
}) => {
  await page.goto(ledger());
  await page.getByRole("combobox", { name: "Product" }).fill(ghee);
  await expect(page).toHaveURL(/productId=/);
  await expect(page.getByText("No movements found")).toBeVisible();
  await page.getByRole("combobox", { name: "Product" }).fill(teaCode);
  await expect(page.getByText(teaCode, { exact: false }).first()).toBeVisible();
  await expect(page.getByText("No movements found")).toHaveCount(0);
});

test("garbage in the URL reads as unfiltered on the ledger, the statement and the document lists", async ({
  page,
}) => {
  const garbage = "from=garbage&to=2026-02-30&productId=abc&supplierId=xyz&customerId=1";
  for (const path of [
    ledger(`?${garbage}`),
    `/${org.slug}/suppliers/${supplierId}/statement?${garbage}`,
    `/${org.slug}/purchasing/receipts?${garbage}`,
    `/${org.slug}/purchasing/invoices?${garbage}`,
    `/${org.slug}/purchasing/payments?${garbage}`,
    `/${org.slug}/purchasing/direct?${garbage}`,
    `/${org.slug}/sales/deliveries?${garbage}`,
    `/${org.slug}/sales/invoices?${garbage}`,
    `/${org.slug}/sales/receipts?${garbage}`,
    `/${org.slug}/sales/orders?${garbage}`,
  ]) {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 }).first()).toBeVisible();
    await expect(page.getByText(/not accepted|VALIDATION_FAILED|Something went wrong/), path).toHaveCount(0);
  }
});

test("supplier statement: picking dates keeps the page and its filter bar", async ({ page }) => {
  await page.goto(`/${org.slug}/suppliers/${supplierId}/statement`);
  await expect(page.getByRole("heading", { level: 1, name: /Statement/ })).toBeVisible();
  await page.getByLabel("From date").fill("2026-10-01");
  await expect(page).toHaveURL(/from=2026-10-01/);
  await page.getByLabel("To date").fill("2026-10-31");
  await expect(page).toHaveURL(/to=2026-10-31/);
  await expect(page.getByRole("heading", { level: 1, name: /Statement/ })).toBeVisible();
  await expect(page.getByText(/not accepted|VALIDATION_FAILED/)).toHaveCount(0);
  await expect(page.getByLabel("From date")).toBeVisible();
});

test("record direct purchase has a page heading", async ({ page }) => {
  await page.goto(`/${org.slug}/purchasing/direct/new`);
  await expect(page.getByRole("heading", { level: 1, name: "Record direct purchase" })).toBeVisible();
});

test("the choose-a-document steps can be narrowed to one supplier or customer; a bad id is ignored", async ({
  page,
}) => {
  await page.goto(`/${org.slug}/purchasing/payments/new`);
  await expect(page.getByRole("heading", { level: 1, name: "Record supplier payment" })).toBeVisible();
  await page.getByRole("combobox", { name: "Supplier" }).fill("Sylhet Tea Estates");
  await expect(page).toHaveURL(new RegExp(`supplierId=${supplierId}`));
  await expect(page.getByText("Nothing is waiting to be paid.")).toBeVisible();
  await expect(page.getByRole("combobox", { name: "Supplier" })).toHaveValue("Sylhet Tea Estates");

  for (const path of [
    "/purchasing/payments/new",
    "/purchasing/invoices/new",
    "/sales/invoices/new",
    "/sales/receipts/new",
  ]) {
    await page.goto(`/${org.slug}${path}?supplierId=not-an-id&customerId=nope`);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText(/not accepted|VALIDATION_FAILED|Something went wrong/), path).toHaveCount(0);
  }
});

test("every document list has its filters, and they survive a date being picked", async ({ page }) => {
  const lists: [path: string, labels: string[]][] = [
    ["/purchasing/orders", ["Status"]],
    ["/purchasing/receipts", ["Supplier", "Warehouse", "From date", "To date"]],
    ["/purchasing/invoices", ["Supplier", "From date", "To date"]],
    ["/purchasing/payments", ["Supplier", "From date", "To date"]],
    ["/purchasing/direct", ["Supplier", "Warehouse", "From date", "To date"]],
    ["/sales/orders", ["Status", "Warehouse"]],
    ["/sales/deliveries", ["Customer", "Warehouse", "From date", "To date"]],
    ["/sales/invoices", ["Customer", "From date", "To date"]],
    ["/sales/receipts", ["Customer", "From date", "To date"]],
  ];
  for (const [path, labels] of lists) {
    await page.goto(`/${org.slug}${path}`);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    for (const label of labels)
      await expect(page.getByLabel(label, { exact: true }), `${path} ${label}`).toBeVisible();
    if (labels.includes("From date")) {
      await page.getByLabel("From date").fill("2098-01-01");
      await expect(page).toHaveURL(/from=2098-01-01/);
      await expect(page.getByText(/not accepted|VALIDATION_FAILED|Something went wrong/), path).toHaveCount(
        0,
      );
      await expect(page.getByLabel("From date")).toBeVisible(); // the bar is still there
    }
  }
});
