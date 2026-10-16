import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Selling follows the place (G3 slice 5): where no place can sell, the page says how to fix it instead of showing a dead form;
 * a place that cannot sell is listed disabled with the reason beside one that can; the org unit responsible is stamped on the
 * order, shown on it, and narrows the list (the unit and everything beneath it).
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const productCode = uniqueCode("OIL");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  await backend.createLocation(organization.id, "DC", "Dhaka centre", "WAREHOUSE"); // holds and receives, cannot sell
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("no place can sell yet: the new-order and quick-sale pages say where to fix it", async ({ page }) => {
  for (const path of ["/sales/orders/new", "/sales/quick-sale"]) {
    await page.goto(url(path));
    await expect(page.getByText("No place is set up to sell yet.")).toBeVisible();
    await expect(page.getByText(/Switch selling on for a place under Organization/)).toBeVisible();
    await expect(page.getByRole("button", { name: /Create sales order|Record sale/ })).toHaveCount(0);
  }
});

test("a store that sells appears beside the warehouse that cannot, which is disabled with the reason", async ({
  page,
}) => {
  const north = await backend.createOrgUnit(org.id, "N", "REGION", "North");
  await backend.createOrgUnit(org.id, "S", "REGION", "South");
  const store = await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE", undefined, north.id);
  const customer = await backend.createCustomer(org.id, uniqueCode("C"), "Banani Mini Mart");
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const oil = await backend.createProduct(org.id, {
    code: productCode,
    name: "Mustard oil",
    baseUomId: uom.id,
  });
  await backend.setProductPrice(org.id, oil.id, "150");
  await backend.createSalesOrder({
    organizationId: org.id,
    locationId: store.id,
    customerId: customer.id,
    productId: oil.id,
    uomId: uom.id,
    quantity: "2",
    unitPrice: "150",
  });

  await page.goto(url("/sales/orders/new"));
  await page.waitForLoadState("networkidle");
  const place = page.getByLabel(/^Sold from/);
  const warehouse = place.locator("option", { hasText: "Dhaka centre" });
  await expect(warehouse).toBeDisabled();
  await expect(warehouse).toContainText("isn't set up to sell");
  await expect(place).toHaveValue(store.id); // the only place that can sell is chosen for the person
});

test("the org unit responsible is shown on the order and narrows the list", async ({ page }) => {
  await page.goto(url("/sales/orders"));
  await page.waitForLoadState("networkidle");
  const orders = page.getByRole("row").filter({ hasText: /SO-/ });
  await expect(orders).toHaveCount(1);

  await page.getByLabel("Org unit").selectOption({ label: "South (S)" });
  await expect(orders).toHaveCount(0);
  await page.getByLabel("Org unit").selectOption({ label: "North (N)" });
  await expect(orders).toHaveCount(1);

  await orders.getByRole("link", { name: /SO-/ }).click();
  await expect(page.getByText("Org unit")).toBeVisible();
  await expect(page.getByText("North", { exact: true })).toBeVisible();
});
