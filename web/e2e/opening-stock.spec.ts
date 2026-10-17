import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/** Opening stock (a sheet of rows → one stock-in adjustment each), on the real backend: the stock and the books start together. */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const milk = uniqueCode("MLK");
const salt = uniqueCode("SLT");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE");
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  await backend.createProduct(org.id, { code: milk, name: "Fresh milk", baseUomId: uom.id });
  await backend.createProduct(org.id, { code: salt, name: "Salt", baseUomId: uom.id });
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

async function fillRow(
  page: import("@playwright/test").Page,
  n: number,
  code: string,
  quantity: string,
  cost: string,
) {
  const row = page.getByRole("group", { name: `Product ${n}` });
  const box = row.getByRole("combobox", { name: "Product" });
  await box.fill(code);
  await box.blur();
  await expect(box).toHaveValue(new RegExp(`^${code} — `));
  await row.getByLabel("Quantity").fill(quantity);
  await row.getByLabel("Unit cost").fill(cost);
}

test("the hub offers it; a missing cost is refused at the field", async ({ page }) => {
  await page.goto(url("/inventory"));
  await page.getByRole("link", { name: /Opening stock/ }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Opening stock" })).toBeVisible();
  await page.waitForLoadState("networkidle");
  await fillRow(page, 1, milk, "10", "");
  await page.getByRole("button", { name: "Record opening stock" }).click();
  await expect(page.getByText(/Enter what one unit cost/)).toBeVisible();
});

test("two products are opened at their cost; the stock shows them and the total is the books' start", async ({
  page,
}) => {
  await page.goto(url("/inventory/opening-stock"));
  await page.waitForLoadState("networkidle");
  await fillRow(page, 1, milk, "10", "40");
  await page.getByRole("button", { name: "Add product" }).click();
  await fillRow(page, 2, salt, "3", "5");
  await expect(page.getByText(/The books will start with/).locator("..")).toContainText("415.00");
  await page.getByRole("button", { name: "Record opening stock" }).click();
  await expect(page.getByRole("heading", { name: "Opening stock recorded" })).toBeVisible();

  await page.goto(url("/inventory/stock"));
  await page.waitForLoadState("networkidle");
  await expect
    .poll(async () => (await page.getByRole("row", { name: new RegExp(milk) }).allInnerTexts()).join(" "))
    .toMatch(/\b10\b/);
  await expect
    .poll(async () => (await page.getByRole("row", { name: new RegExp(salt) }).allInnerTexts()).join(" "))
    .toMatch(/\b3\b/);

  await page.goto(url("/accounting/trial-balance"));
  await expect(page.getByText("Debits equal credits.")).toBeVisible();
});

test("the same product twice is refused before anything is sent", async ({ page }) => {
  await page.goto(url("/inventory/opening-stock"));
  await page.waitForLoadState("networkidle");
  await fillRow(page, 1, milk, "1", "1");
  await page.getByRole("button", { name: "Add product" }).click();
  await fillRow(page, 2, milk, "1", "1");
  await page.getByRole("button", { name: "Record opening stock" }).click();
  await expect(page.getByText("This product (and batch) is already on the sheet.")).toBeVisible();
});
