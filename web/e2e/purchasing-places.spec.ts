import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Receiving follows the place (G3 slice 6): where no place can receive goods, the receive and direct-purchase pages say how to fix
 * it; once a warehouse can, the place is chosen for the person, the goods are received there, and the receipt shows its place and
 * the org unit responsible. The receipts list narrows by place.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
let purchaseOrderId = "";
const productCode = uniqueCode("TEA");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  await backend.createLocation(organization.id, "OFF", "Head office", "OFFICE"); // does nothing with stock
  const supplier = await backend.createSupplier(organization.id, uniqueCode("SUP"), "Sylhet Tea Estates");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Pack");
  const tea = await backend.createProduct(organization.id, {
    code: productCode,
    name: "Tea 250 g",
    baseUomId: uom.id,
  });
  const po = await backend.createApprovedPurchaseOrder({
    organizationId: organization.id,
    supplierId: supplier.id,
    productId: tea.id,
    uomId: uom.id,
    quantity: "10",
    unitCost: "50",
  });
  purchaseOrderId = po.id;
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("no place can receive yet: receiving and direct purchases say where to fix it", async ({ page }) => {
  for (const path of [
    `/purchasing/receipts/new?purchaseOrderId=${purchaseOrderId}`,
    "/purchasing/direct/new",
  ]) {
    await page.goto(url(path));
    await expect(page.getByText("No place is set up to receive goods yet.")).toBeVisible();
    await expect(page.getByText(/Switch receiving on for a place under Organization/)).toBeVisible();
    await expect(page.getByRole("button", { name: /Receive goods|Record direct purchase/ })).toHaveCount(0);
  }
});

test("a warehouse that receives appears beside the office that cannot (disabled with the reason); goods are received there", async ({
  page,
}) => {
  const unit = await backend.createOrgUnit(org.id, "N", "REGION", "North");
  await backend.createLocation(org.id, "DC", "Dhaka centre", "WAREHOUSE", undefined, unit.id);

  await page.goto(url(`/purchasing/receipts/new?purchaseOrderId=${purchaseOrderId}`));
  await page.waitForLoadState("networkidle");
  const place = page.getByLabel(/^Receive into/);
  const office = place.locator("option", { hasText: "Head office" });
  await expect(office).toBeDisabled();
  await expect(office).toContainText("isn't set up to receive goods");
  await expect(place.locator("option:checked")).toContainText("Dhaka centre"); // the only place that can receive is chosen

  await page.getByRole("button", { name: "Receive goods" }).click();
  await page.waitForURL(/\/purchasing\/receipts\/[0-9a-f-]{36}$/);
  await expect(page.getByText("DC", { exact: true })).toBeVisible();
  await expect(page.getByText("North", { exact: true })).toBeVisible(); // the unit responsible when it was received
});

test("the receipts list narrows by place and by org unit", async ({ page }) => {
  await page.goto(url("/purchasing/receipts"));
  await page.waitForLoadState("networkidle");
  const receipts = page.getByRole("row").filter({ hasText: /GRN-/ });
  await expect(receipts).toHaveCount(1);
  await page.getByLabel("Place").selectOption({ label: "Head office (OFF)" });
  await expect(receipts).toHaveCount(0);
  await page.getByLabel("Place").selectOption({ label: "Dhaka centre (DC)" });
  await expect(receipts).toHaveCount(1);
  await page.getByLabel("Org unit").selectOption({ label: "North (N)" });
  await expect(receipts).toHaveCount(1);
});
