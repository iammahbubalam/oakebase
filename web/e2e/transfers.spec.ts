import { expect, test } from "./support/test";
import type { Page } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Stock moving between two places (G3 slice 4), through the real backend: asked for by the shop, sent short by the centre,
 * counted short by the shop (the rest is lost in transit); a request refused; a request withdrawn; a move in one step.
 * The administrator holds every right, so this proves the flow; who may do which step is proved by the unit matrices and the
 * persona suite.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const productCode = uniqueCode("MLK");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const centre = await backend.createLocation(organization.id, "DC", "Dhaka centre", "WAREHOUSE");
  await backend.createLocation(organization.id, "GUL", "Gulshan shop", "STORE");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Litre");
  const milk = await backend.createProduct(organization.id, {
    code: productCode,
    name: "Milk",
    baseUomId: uom.id,
  });
  await backend.addStock(centre.id, milk.id, "30", "40");
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;
const badge = (page: Page, text: string) => page.locator("span").filter({ hasText: new RegExp(`^${text}$`) });

/** Opens the new-transfer form (hydrated), picks a way in and the product. */
async function startTransfer(
  page: Page,
  way: RegExp,
  from: string,
  to: string,
  fromLabel: RegExp,
  toLabel: RegExp,
  quantity: string,
) {
  await page.goto(url("/inventory/transfers/new"));
  await page.waitForLoadState("networkidle");
  await page.getByRole("radio", { name: way }).check();
  await page.getByLabel(fromLabel).selectOption({ label: from });
  await page.getByLabel(toLabel).selectOption({ label: to });
  await page.getByRole("combobox", { name: /^Product/ }).fill(productCode);
  await page.getByLabel(/^Quantity/).fill(quantity);
}

/** The product's stock row at a place — polled, because choosing a place redraws the list. */
async function expectStock(page: Page, place: string, quantity: RegExp) {
  await page.goto(url("/inventory/stock"));
  await page.waitForLoadState("networkidle");
  await page.getByLabel("Place:").selectOption({ label: place });
  await expect
    .poll(async () =>
      (await page.getByRole("row", { name: new RegExp(productCode) }).allInnerTexts()).join(" "),
    )
    .toMatch(quantity);
}

test("asked for, sent short, counted short: the shortage is lost in transit and each place shows its own balance", async ({
  page,
}) => {
  await startTransfer(
    page,
    /^Ask for stock/,
    "Dhaka centre (DC)",
    "Gulshan shop (GUL)",
    /^Ask for it from/,
    /^It comes to/,
    "10",
  );
  await page.getByRole("button", { name: "Request stock" }).click();
  await page.waitForURL(/\/inventory\/transfers\/[0-9a-f-]{36}$/);
  await expect(badge(page, "Requested")).toBeVisible();

  // The centre sends 6 of the 10 asked for.
  await page.waitForLoadState("networkidle");
  await page.getByLabel("Sending now").fill("6");
  await page.getByRole("button", { name: "Send stock" }).click();
  await expect(badge(page, "On the way")).toBeVisible();

  // The shop counts 4 of the 6 that were sent: 2 are lost on the way.
  await page.waitForLoadState("networkidle");
  await page.getByLabel("Arrived", { exact: true }).fill("4");
  await page.getByRole("button", { name: "Confirm received" }).click();
  await expect(badge(page, "Received")).toBeVisible();
  await expect(page.getByText(/lost in transit/)).toBeVisible();

  await expectStock(page, "Dhaka centre (DC)", /\b24\b/); // 30 − 6 sent
  await expectStock(page, "Gulshan shop (GUL)", /\b4\b/); // only what arrived
});

test("a request can be refused by the place that would send, and withdrawn by the place that asked", async ({
  page,
}) => {
  await startTransfer(
    page,
    /^Ask for stock/,
    "Dhaka centre (DC)",
    "Gulshan shop (GUL)",
    /^Ask for it from/,
    /^It comes to/,
    "3",
  );
  await page.getByRole("button", { name: "Request stock" }).click();
  await page.waitForURL(/\/inventory\/transfers\/[0-9a-f-]{36}$/);
  await page.waitForLoadState("networkidle");
  await page.getByRole("button", { name: "Refuse" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Refuse request" }).click();
  await expect(badge(page, "Refused")).toBeVisible();
  await expect(page.getByRole("button", { name: "Send stock" })).toHaveCount(0); // nothing left to do

  await startTransfer(
    page,
    /^Ask for stock/,
    "Dhaka centre (DC)",
    "Gulshan shop (GUL)",
    /^Ask for it from/,
    /^It comes to/,
    "2",
  );
  await page.getByRole("button", { name: "Request stock" }).click();
  await page.waitForURL(/\/inventory\/transfers\/[0-9a-f-]{36}$/);
  await page.waitForLoadState("networkidle");
  await page.getByRole("button", { name: "Withdraw" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Withdraw request" }).click();
  await expect(badge(page, "Cancelled")).toBeVisible();
});

test("moving now: one step, it leaves and arrives at once", async ({ page }) => {
  await expectStock(page, "Dhaka centre (DC)", /\b24\b/);
  await startTransfer(
    page,
    /^Move it now/,
    "Dhaka centre (DC)",
    "Gulshan shop (GUL)",
    /^Move it from/,
    /^Move it to/,
    "5",
  );
  await page.getByRole("button", { name: "Move stock" }).click();
  await page.waitForURL(/\/inventory\/transfers\/[0-9a-f-]{36}$/);
  await expect(badge(page, "Received")).toBeVisible();
  await expectStock(page, "Dhaka centre (DC)", /\b19\b/);
  await expectStock(page, "Gulshan shop (GUL)", /\b9\b/);
});
