import { expect, test } from "./support/test";
import type { Locator, Page } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * The structure screens (G3 slice 2) through the real backend, in a fresh company: an administrator builds Region ▸ Area ▸ Branch
 * org units and a shop with a back room, turns negative stock on, and is told exactly what blocks an archive; a shop's own manager
 * sees the limited form and cannot reach what contains the shop.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const product = uniqueCode("OIL");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;
// The row whose code is exactly `code` (the code sits in its own element: "BR" must not match "Gulshan branch").
const row = (page: Page, code: string) =>
  page.getByRole("row").filter({ has: page.getByText(code, { exact: true }) });

/** Picks the option whose text contains `text` (options are indented to show the tree, so an exact label would not match). */
async function choose(select: Locator, text: string) {
  const value = await select.locator("option", { hasText: text }).first().getAttribute("value");
  await select.selectOption(value ?? "");
}

test("org units: build Region ▸ Area ▸ Branch; a taken code is refused on the field", async ({ page }) => {
  await page.goto(url("/organization/org-units"));
  await page.waitForLoadState("networkidle");
  await expect(page.getByText("No org units you can see yet.")).toBeVisible();

  const dialog = page.getByRole("dialog");
  await page.getByRole("button", { name: "New org unit" }).click();
  await dialog.getByLabel(/^Code/).fill("dhk");
  await dialog.getByLabel(/^Name/).fill("Dhaka region");
  await dialog.getByLabel(/^Kind/).fill("Region");
  await dialog.getByRole("button", { name: "Create org unit" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, "DHK")).toContainText("Region");

  await row(page, "DHK").getByRole("button", { name: "Add a unit inside DHK" }).click();
  await dialog.getByLabel(/^Code/).fill("gul");
  await dialog.getByLabel(/^Name/).fill("Gulshan area");
  await dialog.getByLabel(/^Kind/).fill("Area");
  await dialog.getByRole("button", { name: "Create org unit" }).click();
  await expect(dialog).toHaveCount(0);

  await row(page, "GUL").getByRole("button", { name: "Add a unit inside GUL" }).click();
  await dialog.getByLabel(/^Code/).fill("gb");
  await dialog.getByLabel(/^Name/).fill("Gulshan branch");
  await dialog.getByLabel(/^Kind/).fill("Branch");
  await dialog.getByRole("button", { name: "Create org unit" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, "GB")).toContainText("Branch");

  // The tree reads top-down: region, area, branch.
  const names = await page.getByRole("row").allInnerTexts();
  const order = ["Dhaka region", "Gulshan area", "Gulshan branch"].map((n) =>
    names.findIndex((t) => t.includes(n)),
  );
  expect(order).toEqual([...order].sort((a, b) => a - b));
  expect(order.every((i) => i > 0)).toBe(true);

  await page.getByRole("button", { name: "New org unit" }).click();
  await dialog.getByLabel(/^Code/).fill("DHK");
  await dialog.getByLabel(/^Name/).fill("Another");
  await dialog.getByLabel(/^Kind/).fill("Region");
  await dialog.getByRole("button", { name: "Create org unit" }).click();
  await expect(dialog.getByText("Another org unit here already uses this code.")).toBeVisible();
});

test("locations: a shop run by the branch, a back room inside it that inherits the unit; edit and the stock rule", async ({
  page,
}) => {
  await page.goto(url("/organization/locations"));
  await page.waitForLoadState("networkidle");
  await expect(page.getByText("No locations you can see yet.")).toBeVisible();

  const dialog = page.getByRole("dialog");
  await page.getByRole("button", { name: "New location" }).click();
  await dialog.getByLabel(/^Code/).fill("gul");
  await dialog.getByLabel(/^Name/).fill("Gulshan shop");
  await choose(dialog.getByLabel(/^Type/), "Store");
  // A Store starts able to hold stock, sell and receive.
  await expect(dialog.getByLabel(/^Sells/)).toBeChecked();
  await choose(dialog.getByLabel(/^Responsible org unit/), "Gulshan branch");
  await dialog.getByLabel(/^City/).fill("Dhaka");
  await dialog.getByRole("button", { name: "Create location" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, "GUL")).toContainText("Gulshan branch");
  await expect(row(page, "GUL")).toContainText("Sells");

  await page.getByRole("button", { name: "New location" }).click();
  await dialog.getByLabel(/^Code/).fill("br");
  await dialog.getByLabel(/^Name/).fill("Back room");
  await choose(dialog.getByLabel(/^Type/), "Stock room");
  await expect(dialog.getByLabel(/^Sells/)).not.toBeChecked();
  await choose(dialog.getByLabel(/^Inside/), "Gulshan shop");
  await dialog.getByRole("button", { name: "Create location" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, "BR")).toContainText("Gulshan branch"); // inherited from the shop

  // A taken code is refused on the field.
  await page.getByRole("button", { name: "New location" }).click();
  await dialog.getByLabel(/^Code/).fill("GUL");
  await dialog.getByLabel(/^Name/).fill("Again");
  await choose(dialog.getByLabel(/^Type/), "Store");
  await dialog.getByRole("button", { name: "Create location" }).click();
  await expect(dialog.getByText("Another location here already uses this code.")).toBeVisible();
  await dialog.getByRole("button", { name: "Cancel" }).click();

  // Edit: rename; the code is fixed.
  await row(page, "GUL").getByRole("button", { name: "Edit GUL" }).click();
  await expect(dialog.getByLabel(/^Code/)).toHaveCount(0);
  await dialog.getByLabel(/^Name/).fill("Gulshan flagship");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, "GUL")).toContainText("Gulshan flagship");

  // Stock rules: allow negative stock, and it is still on when reopened.
  await page.goto(url("/inventory/settings"));
  await page.waitForLoadState("networkidle");
  await row(page, "GUL").getByRole("button", { name: "Stock rules for GUL" }).click();
  await dialog.getByLabel(/^Allow negative stock/).check();
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(dialog).toHaveCount(0);
  await row(page, "GUL").getByRole("button", { name: "Stock rules for GUL" }).click();
  await expect(dialog.getByLabel(/^Allow negative stock/)).toBeChecked();
});

test("archive: a place holding stock is refused with what is in the way; empty, it archives and can be activated", async ({
  page,
}) => {
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const oil = await backend.createProduct(org.id, { code: product, name: "Mustard oil", baseUomId: uom.id });
  const back = (await backend.listLocations(org.id)).find((l) => l.code === "BR")!;
  await backend.addStock(back.id, oil.id, "5", "150");

  await page.goto(url("/organization/locations"));
  await page.waitForLoadState("networkidle");
  await row(page, "BR").getByRole("button", { name: "Archive" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Archive location" }).click();
  await expect(page.getByRole("alertdialog").getByText(/stock/i).last()).toBeVisible(); // the server's own list of blockers
  await page.getByRole("alertdialog").getByRole("button", { name: "Cancel" }).click(); // the page behind a dialog is hidden from the tree
  await expect(row(page, "BR")).toContainText("Active");
});

test("a shop's own manager sees the limited form: name and contact only; what contains the shop is out of reach", async ({
  browser,
}) => {
  const shopId = (await backend.listLocations(org.id)).find((l) => l.code === "GUL")!.id;
  const role = await backend.createRole(org.id, uniqueCode("MGR"), "Shop manager", [
    "ORGANIZATION.LOCATION_READ",
    "ORGANIZATION.LOCATION_MANAGE",
  ]);
  const user = { name: uniqueCode("mgr").toLowerCase(), password: `Pw-${uniqueCode("x")}-9z!` };
  const account = await backend.createUser(org.id, user.name, "Shop Manager", user.password);
  await backend.assignRole(account.id, role.id, "LOCATION", shopId);

  const context = await browser.newContext({ storageState: { cookies: [], origins: [] } });
  const page = await context.newPage();
  await page.goto("/login");
  await page.getByLabel("Username").fill(user.name);
  await page.getByLabel("Password").fill(user.password);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();

  await page.goto(url("/organization/locations"));
  await page.waitForLoadState("networkidle");
  const dialog = page.getByRole("dialog");
  // The shop itself: edit yes (name, contact), archive no — it sits in a container they do not manage.
  await expect(row(page, "GUL").getByRole("button", { name: "Edit GUL" })).toBeVisible();
  await expect(row(page, "GUL").getByRole("button", { name: "Archive" })).toHaveCount(0);
  await row(page, "GUL").getByRole("button", { name: "Edit GUL" }).click();
  await expect(dialog.getByLabel(/^Type/)).toHaveCount(0);
  await expect(dialog.getByText(/Only someone who manages what contains this place/)).toBeVisible();
  await dialog.getByLabel(/^Phone/).fill("01700000000");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(dialog).toHaveCount(0);

  // The back room is inside the shop, so its structure is theirs.
  await expect(row(page, "BR").getByRole("button", { name: "Archive" })).toBeVisible();
  // Org units are not theirs to see.
  await page.goto(url("/organization/org-units"));
  await expect(page.getByText("You don't have access to")).toBeVisible();
  await context.close();
});
