import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Pickers over long lists (H-5): the customer and supplier boxes ask the server for what was typed — a few rows, never
 * the whole table — so a row far past any page can still be found by name, by code (or, for customers, by phone), and a
 * filter in the URL shows its name without a list being loaded. Real backend, own organization with 60 of each.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const prefix = uniqueCode("PK");
const milk = uniqueCode("MLK");
let target: { id: string; code: string };
const TARGET_NAME = "Zenith Traders";
const SUPPLIER_NAME = "Highland Dairy";
const PRODUCT_NAME = "Premium Ghee Tin";
let product: { id: string; code: string };
let supplier: { id: string; code: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  await backend.createLocation(org.id, "SH-A", "Main store");
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const product = await backend.createProduct(org.id, { code: milk, name: "Fresh milk", baseUomId: uom.id });
  await backend.setProductPrice(org.id, product.id, "75");
  for (let start = 1; start <= 60; start += 10) {
    await Promise.all(
      Array.from({ length: 10 }, (_, i) => {
        const n = start + i;
        const no = String(n).padStart(3, "0");
        return n === 57
          ? backend.createCustomer(org.id, `${prefix}-${no}`, TARGET_NAME, "01711222333").then((c) => {
              target = { id: c.id, code: c.code };
            })
          : backend.createCustomer(org.id, `${prefix}-${no}`, `Shop number ${no}`);
      }),
    );
  }
});

test.beforeAll(async () => {
  for (let start = 1; start <= 60; start += 10) {
    await Promise.all(
      Array.from({ length: 10 }, (_, i) => {
        const n = start + i;
        const no = String(n).padStart(3, "0");
        return n === 57
          ? backend.createSupplier(org.id, `${prefix}-S${no}`, SUPPLIER_NAME).then((s) => {
              supplier = { id: s.id, code: s.code };
            })
          : backend.createSupplier(org.id, `${prefix}-S${no}`, `Farm number ${no}`);
      }),
    );
  }
});

test.beforeAll(async () => {
  const uom = await backend.createUom(org.id, uniqueCode("T"), "Tin");
  for (let start = 1; start <= 60; start += 10) {
    await Promise.all(
      Array.from({ length: 10 }, (_, i) => {
        const n = start + i;
        const no = String(n).padStart(3, "0");
        return n === 57
          ? backend
              .createProduct(org.id, { code: `${prefix}-P${no}`, name: PRODUCT_NAME, baseUomId: uom.id })
              .then(async (p) => {
                await backend.setProductPrice(org.id, p.id, "90");
                product = { id: p.id, code: p.code };
              })
          : backend.createProduct(org.id, {
              code: `${prefix}-P${no}`,
              name: `Item number ${no}`,
              baseUomId: uom.id,
            });
      }),
    );
  }
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("the box offers a few customers at first, and typing finds one far past them", async ({ page }) => {
  await page.goto(url("/sales/orders/new"));
  await page.waitForLoadState("networkidle");
  const box = page.getByRole("combobox", { name: /^Customer/ });
  await box.click();
  const suggestions = page.getByRole("listbox").getByRole("option");
  await expect(suggestions.first()).toBeVisible();
  expect(await suggestions.count()).toBeLessThanOrEqual(20); // a few rows, not sixty

  await box.fill(TARGET_NAME);
  await expect(suggestions).toHaveCount(1);
  await suggestions.click();
  await expect(box).toHaveValue(`${TARGET_NAME} (${target.code})`);
});

test("a code typed whole selects its customer, and the order is created for them", async ({ page }) => {
  await page.goto(url("/sales/orders/new"));
  await page.waitForLoadState("networkidle");
  await page.getByRole("combobox", { name: /^Customer/ }).fill(target.code);
  await expect(page.getByRole("combobox", { name: /^Customer/ })).toHaveValue(target.code); // the text typed stays while typing
  const line = page.getByRole("group", { name: "Line 1" });
  await line.getByRole("combobox", { name: "Product" }).fill(milk);
  await expect(line.getByLabel("Unit price")).toHaveValue("75"); // priced for the customer that was found
  await line.getByLabel("Quantity").fill("3");
  await page.getByRole("button", { name: "Save draft" }).click();
  await expect(page).toHaveURL(/\/sales\/orders\/[0-9a-f-]{36}$/);
  await expect(page.getByText(TARGET_NAME).first()).toBeVisible();
});

test("a phone number typed at the counter finds the customer, however it is written", async ({ page }) => {
  await page.goto(url("/sales/quick-sale"));
  await page.waitForLoadState("networkidle");
  const box = page.getByRole("combobox", { name: /^Customer/ });
  await box.fill("01711-222 333");
  await expect(page.getByRole("option", { name: new RegExp(TARGET_NAME) })).toBeVisible();
  await page.getByRole("option", { name: new RegExp(TARGET_NAME) }).click();
  await expect(box).toHaveValue(`${TARGET_NAME} (${target.code})`);
});

test("a customer in the address shows its name in the filter, and clearing the box removes it", async ({
  page,
}) => {
  await page.goto(url(`/sales/invoices?customerId=${target.id}`));
  await page.waitForLoadState("networkidle");
  const filter = page.getByLabel("Customer", { exact: true });
  await expect(filter).toHaveValue(`${TARGET_NAME} (${target.code})`);
  await filter.fill("");
  await expect(page).not.toHaveURL(/customerId=/);
});

test("an unknown customer id in the address leaves the filter empty instead of breaking the page", async ({
  page,
}) => {
  await page.goto(url("/sales/deliveries?customerId=00000000-0000-7000-8000-000000000000"));
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expect(page.getByText(/Something went wrong/)).toHaveCount(0);
  await expect(page.getByLabel("Customer", { exact: true })).toHaveValue("");
});

test("a supplier far past the first rows is found by name and the purchase order is saved for them", async ({
  page,
}) => {
  await page.goto(url("/purchasing/orders/new"));
  await page.waitForLoadState("networkidle");
  const box = page.getByRole("combobox", { name: /^Supplier/ });
  await box.fill("Highland");
  const suggestions = page.getByRole("listbox").getByRole("option");
  await expect(suggestions).toHaveCount(1);
  await suggestions.click();
  await expect(box).toHaveValue(`${SUPPLIER_NAME} (${supplier.code})`);
  const line = page.getByRole("group", { name: "Line 1" });
  await line.getByRole("combobox", { name: "Product" }).fill(milk);
  await line.getByLabel("Quantity").fill("4");
  await line.getByLabel("Unit cost").fill("30");
  await page.getByRole("button", { name: "Save draft" }).click();
  await expect(page).toHaveURL(/\/purchasing\/orders\/[0-9a-f-]{36}$/);
  await expect(page.getByText(SUPPLIER_NAME).first()).toBeVisible();
});

test("a supplier code typed whole selects it even when the person tabs on at once", async ({ page }) => {
  await page.goto(url("/purchasing/orders/new"));
  await page.waitForLoadState("networkidle");
  const box = page.getByRole("combobox", { name: /^Supplier/ });
  await box.fill(supplier.code);
  await page.getByRole("group", { name: "Line 1" }).getByRole("combobox", { name: "Product" }).click(); // leaves the box
  await expect(box).toHaveValue(`${SUPPLIER_NAME} (${supplier.code})`);
});

test("a supplier in the address shows its name in the filter, and clearing the box removes it", async ({
  page,
}) => {
  await page.goto(url(`/purchasing/invoices?supplierId=${supplier.id}`));
  await page.waitForLoadState("networkidle");
  const filter = page.getByLabel("Supplier", { exact: true });
  await expect(filter).toHaveValue(`${SUPPLIER_NAME} (${supplier.code})`);
  await filter.fill("");
  await expect(page).not.toHaveURL(/supplierId=/);
});

test("a product far past the first rows is found by name and priced, and the order is saved with it", async ({
  page,
}) => {
  await page.goto(url("/sales/orders/new"));
  await page.waitForLoadState("networkidle");
  await page.getByRole("combobox", { name: /^Customer/ }).fill(TARGET_NAME);
  const line = page.getByRole("group", { name: "Line 1" });
  const box = line.getByRole("combobox", { name: "Product" });
  await box.fill("Premium Ghee");
  const suggestions = page.getByRole("listbox").getByRole("option");
  await expect(suggestions).toHaveCount(1);
  await suggestions.click();
  await expect(box).toHaveValue(`${product.code} — ${PRODUCT_NAME}`);
  await expect(page.getByRole("combobox", { name: /^Customer/ })).toHaveValue(/Zenith Traders \(/);
  await expect(line.getByLabel("Unit price")).toHaveValue("90"); // the catalog price of the product that was found
  await line.getByLabel("Quantity").fill("2");
  await page.getByRole("button", { name: "Save draft" }).click();
  await expect(page).toHaveURL(/\/sales\/orders\/[0-9a-f-]{36}$/);
  await expect(page.getByText(PRODUCT_NAME).first()).toBeVisible();
});

test("an opening balance is recorded for a product found by its code", async ({ page }) => {
  await page.goto(url("/inventory/adjustments/new"));
  await page.waitForLoadState("networkidle");
  await page.getByRole("combobox", { name: /^Product/ }).fill(product.code);
  await expect(page.getByRole("combobox", { name: /^Product/ })).toHaveValue(product.code); // the text stays while typing
  await page.getByLabel(/^Quantity/).fill("5");
  await page.getByLabel(/^Unit cost/).fill("10");
  await page.getByRole("button", { name: "Record adjustment" }).click();
  await expect(page.getByText("Stock adjustment recorded")).toBeVisible();
  await expect(page).toHaveURL(new RegExp(`/catalog/products/${product.id}$`));
});

test("a product in the address shows its name in the movement ledger and the reservations filter", async ({
  page,
}) => {
  for (const path of ["/inventory/movements", "/inventory/reservations"]) {
    await page.goto(url(`${path}?productId=${product.id}`));
    await page.waitForLoadState("networkidle");
    await expect(page.getByLabel("Product", { exact: true })).toHaveValue(
      `${product.code} — ${PRODUCT_NAME}`,
    );
  }
  await page.goto(url("/inventory/movements"));
  await page.waitForLoadState("networkidle");
  const filter = page.getByLabel("Product", { exact: true });
  await filter.fill(product.code);
  await expect(page).toHaveURL(new RegExp(`productId=${product.id}`));
});
