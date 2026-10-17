import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Next-day demand (B-009), through the real backend: what is wanted on a day against the shelf, the shortfall named in words,
 * and "Prepare" turning a standing order into a draft — which moves its quantity from "standing orders" to "drafted" and leaves
 * the need unchanged.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const milkCode = uniqueCode("MLK");
const unitCode = uniqueCode("U"); // unit codes are global, so each run has its own
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const day = (() => {
  const d = new Date(Date.now() + 2 * 86_400_000); // two days ahead: after today in any organization's own day
  return {
    input: d.toISOString().slice(0, 10),
    shown: `${d.getUTCDate()} ${MONTHS[d.getUTCMonth()]} ${d.getUTCFullYear()}`,
  };
})();

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const shop = await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE");
  const customer = await backend.createCustomer(org.id, uniqueCode("C"), "Seagull Hotel");
  const uom = await backend.createUom(org.id, unitCode, "Litre");
  const milk = await backend.createProduct(org.id, { code: milkCode, name: "Fresh milk", baseUomId: uom.id });
  await backend.setProductPrice(org.id, milk.id, "75");
  await backend.addStock(shop.id, milk.id, "100", "40");
  // 30 L drafted for the day by hand, and 90 L due from a standing order with no draft yet: 120 L needed, 100 L on the shelf.
  await backend.createSalesOrder({
    organizationId: org.id,
    locationId: shop.id,
    customerId: customer.id,
    productId: milk.id,
    uomId: uom.id,
    quantity: "30",
    unitPrice: "75",
    scheduledFor: day.input,
  });
  await backend.createStandingOrderOn({
    organizationId: org.id,
    locationId: shop.id,
    customerId: customer.id,
    productId: milk.id,
    uomId: uom.id,
    quantity: "90",
    date: day.input,
  });
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("the demand for a day: needs, the shelf and the shortfall in words, and Prepare is offered", async ({
  page,
}) => {
  await page.goto(url(`/sales/demand?date=${day.input}`));
  await expect(page.getByRole("heading", { level: 1, name: "Next-day demand" })).toBeVisible();
  await expect(page.getByText(/1 product across 1 place · 1 product short/)).toBeVisible();
  const totals = page.getByRole("region", { name: "By product — all places" });
  await expect(totals.getByText("Fresh milk")).toBeVisible();
  await expect(totals.getByText(`Short 20 ${unitCode}`)).toBeVisible(); // 120 needed, 100 on the shelf
  const place = page.getByRole("region", { name: /Gulshan shop/ });
  await expect(place.getByText("1 product short")).toBeVisible();
  await expect(place.getByRole("cell", { name: `100 ${unitCode}` })).toBeVisible(); // on the shelf
  await expect(page.getByRole("button", { name: "Prepare 1 draft order" })).toBeVisible();
});

test("Prepare turns the standing order into a draft: the quantity moves, the need and the shortfall stay", async ({
  page,
}) => {
  await page.goto(url(`/sales/demand?date=${day.input}`));
  const place = page.getByRole("region", { name: /Gulshan shop/ });
  const row = place.getByRole("row", { name: /Fresh milk/ });
  await expect(row.getByRole("cell").nth(1)).toHaveText(`90 ${unitCode}`); // standing orders
  await expect(row.getByRole("cell").nth(2)).toHaveText(`30 ${unitCode}`); // drafted

  await page.getByRole("button", { name: "Prepare 1 draft order" }).click();
  await expect(page.getByText(/reserves no stock and checks no credit/)).toBeVisible();
  await page.getByRole("alertdialog").getByRole("button", { name: "Prepare 1 draft order" }).click();
  await expect(page.getByText("1 draft order prepared")).toBeVisible();

  const after = page.getByRole("region", { name: /Gulshan shop/ }).getByRole("row", { name: /Fresh milk/ });
  await expect(after.getByRole("cell").nth(1)).toHaveText(`0 ${unitCode}`);
  await expect(after.getByRole("cell").nth(2)).toHaveText(`120 ${unitCode}`);
  await expect(after.getByRole("cell").nth(4)).toHaveText(`120 ${unitCode}`); // the need did not change
  await expect(after.getByText(`Short 20 ${unitCode}`)).toBeVisible();
  await expect(page.getByRole("button", { name: /Prepare/ })).toHaveCount(0);
});

test("a day with nothing wanted says so; the day defaults to tomorrow; the hub links here", async ({
  page,
}) => {
  await page.goto(url("/sales/demand?date=2031-01-01"));
  await expect(page.getByText("Nothing is wanted on this day")).toBeVisible();
  await page.goto(url("/sales/demand"));
  await expect(page.getByLabel("Day")).toHaveValue(/^\d{4}-\d{2}-\d{2}$/);
  await page.goto(url("/sales"));
  await page.getByRole("link", { name: /Next-day demand/ }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Next-day demand" })).toBeVisible();
});

test("garbage in the address reads as unfiltered", async ({ page }) => {
  await page.goto(url("/sales/demand?date=soon&locationId=abc&orgUnitId=nope"));
  await expect(page.getByRole("heading", { level: 1, name: "Next-day demand" })).toBeVisible();
  await expect(page.getByText(/not accepted|VALIDATION_FAILED|Something went wrong/)).toHaveCount(0);
});
