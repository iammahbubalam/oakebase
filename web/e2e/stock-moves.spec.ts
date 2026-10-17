import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * The stock writes through the UI (audit 2026-10-11 H-2): bring opening stock in with an adjustment, move part of it to
 * the second place with a transfer (sent, then confirmed on arrival), and see the movements and the balance per place.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
let orgId: string;
const productCode = uniqueCode("OIL");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  orgId = organization.id;
  await backend.createLocation(organization.id, "WH-A", "Main store", "WAREHOUSE");
  await backend.createLocation(organization.id, "WH-B", "Branch store", "WAREHOUSE");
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
  await page.waitForLoadState("networkidle"); // hydrated: a select changed before that is put back to its default
  await page.getByLabel(/^Place/).selectOption({ label: "Main store (WH-A)" });
  await page.getByLabel(/^Quantity/).fill("20");
  await page.getByLabel(/^Unit cost/).fill("150");
  await page.getByRole("button", { name: "Record adjustment" }).click();
  await expect(page.getByText("Select a product.")).toBeVisible();

  // The product box searches the server as one types: the code, then leaving the box, holds the product.
  const product = page.getByRole("combobox", { name: /^Product/ });
  await product.fill(productCode);
  await product.blur();
  await expect(product).toHaveValue(new RegExp(`^${productCode} — Mustard oil`));
  await page.getByRole("button", { name: "Record adjustment" }).click();
  await expect(page.getByText("Stock adjustment recorded")).toBeVisible();
});

test("a transfer moves part of it: sent from one place, confirmed at the other; each place shows its own balance", async ({
  page,
}) => {
  await page.goto(url("/inventory/transfers/new"));
  await page.waitForLoadState("networkidle");
  await page.getByLabel("Send stock out of here").check();
  await page.getByLabel(/^Send it from/).selectOption({ label: "Main store (WH-A)" });
  await page.getByLabel(/^Send it to/).selectOption({ label: "Branch store (WH-B)" });
  await page.getByRole("combobox", { name: /^Product/ }).fill(productCode);
  await page.getByLabel(/^Quantity/).fill("30");
  await page.getByRole("button", { name: "Send stock" }).click();
  await expect(
    page.getByText("The place that sends does not hold enough of a product for this."),
  ).toBeVisible(); // only 20 there

  await page.getByLabel(/^Quantity/).fill("8");
  await page.getByRole("button", { name: "Send stock" }).click();
  await page.waitForURL(/\/inventory\/transfers\/[0-9a-f-]{36}$/);
  await expect(page.getByText("On the way").first()).toBeVisible();

  // The sending place already shows less; the other place has it once it is confirmed.
  await page.getByRole("button", { name: "Confirm received" }).click();
  await expect(page.getByText("Received").first()).toBeVisible();

  await page.goto(url("/inventory/movements"));
  await page.getByLabel("Place").selectOption({ label: "Main store (WH-A)" });
  const table = page.getByRole("table");
  await expect(table.getByText(productCode).first()).toBeVisible();
  await expect
    .poll(() => table.getByRole("row").filter({ hasText: productCode }).count())
    .toBeGreaterThanOrEqual(2); // this place: +20 in, −8 out (the list redraws after the place is chosen)

  await page.goto(url("/inventory/stock"));
  await page.getByLabel("Place:").selectOption({ label: "Main store (WH-A)" });
  await expect(page.getByRole("row", { name: new RegExp(`${productCode}.*\\b12\\b`) })).toBeVisible();
});

test("a place that cannot hold stock is listed disabled with the reason; a date in the far future is refused on the date field", async ({
  page,
}) => {
  const office = await backend.createLocation(orgId, "OFF", "Head office", "OFFICE");
  expect(office.capabilities).toEqual([]);
  await page.goto(url("/inventory/adjustments/new"));
  await page.waitForLoadState("networkidle");

  const place = page.getByLabel(/^Place/);
  const officeOption = place.locator("option", { hasText: "Head office" });
  await expect(officeOption).toBeDisabled();
  await expect(officeOption).toContainText("isn't set up to hold stock");

  // The product box searches the server as one types: the code, then leaving the box, holds the product.
  const product = page.getByRole("combobox", { name: /^Product/ });
  await product.fill(productCode);
  await product.blur();
  await expect(product).toHaveValue(new RegExp(`^${productCode} — Mustard oil`));
  await page.getByLabel(/^Quantity/).fill("1");
  await page.getByLabel(/^Date & time/).fill("2099-01-01T10:00");
  await page.getByRole("button", { name: "Record adjustment" }).click();
  await expect(page.getByText("That date is too far ahead. Check the year.")).toBeVisible();
});
