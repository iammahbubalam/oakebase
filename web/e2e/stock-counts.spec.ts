import { expect, test } from "./support/test";
import type { Page } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Counting a shelf (G3 slice 9), through the real backend: the sheet starts from what the books hold, the person types what is
 * there (a blank is not counted; zero is none found), the difference is never typed, posting corrects the books and cannot be
 * repeated; a counter who may not adjust stock gets a blind sheet and cannot post.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const counterToken = { name: uniqueCode("cnt").toLowerCase(), password: `Pw-${uniqueCode("x")}-9z!` };
const milkCode = uniqueCode("MLK");
const gheeCode = uniqueCode("GHE");
let countId = "";

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const shop = await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE");
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const milk = await backend.createProduct(org.id, { code: milkCode, name: "Milk", baseUomId: uom.id });
  const ghee = await backend.createProduct(org.id, { code: gheeCode, name: "Ghee", baseUomId: uom.id });
  await backend.addStock(shop.id, milk.id, "10", "40");
  await backend.addStock(shop.id, ghee.id, "4", "50");
  // A counter: may count and read stock at the shop, may not adjust it — so the sheet is blind and cannot be posted.
  const role = await backend.createRole(org.id, uniqueCode("CNT"), "Shelf counter", [
    "INVENTORY.COUNT",
    "INVENTORY.READ",
  ]);
  const user = await backend.createUser(org.id, counterToken.name, "Shelf Counter", counterToken.password);
  await backend.assignRole(user.id, role.id, "LOCATION", shop.id);
  // The catalog is the organization's, so reading products is its own (organization-wide) role — the guide's "lookups".
  const lookups = await backend.createRole(org.id, uniqueCode("LKP"), "Lookups", [
    "CATALOG.PRODUCT_READ",
    "CATALOG.UOM_READ",
  ]);
  await backend.assignRole(user.id, lookups.id, "ORGANIZATION", org.id);
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;
const counted = (page: Page, name: string) => page.getByLabel(`Counted: ${name}`);

async function expectStock(page: Page, product: string, quantity: RegExp) {
  await page.goto(url("/inventory/stock"));
  await page.waitForLoadState("networkidle");
  await expect
    .poll(async () => (await page.getByRole("row", { name: new RegExp(product) }).allInnerTexts()).join(" "))
    .toMatch(quantity);
}

test("count the shelf: the sheet starts from the books, differences are computed, posting corrects the stock", async ({
  page,
}) => {
  await page.goto(url("/inventory/counts/new"));
  await page.waitForLoadState("networkidle");
  await page.getByRole("button", { name: "Open count" }).click();
  await page.waitForURL(/\/inventory\/counts\/[0-9a-f-]{36}$/);
  countId = page.url().split("/").pop()!;

  await expect(page.getByRole("columnheader", { name: "Books say" })).toBeVisible();
  await expect(page.getByText("not counted")).toHaveCount(2); // the difference of each row: blank is not zero
  await page.waitForLoadState("networkidle");

  await counted(page, "Milk").fill("7");
  await expect(page.getByText("3 short")).toBeVisible();
  await page.getByLabel("Reason: Milk").selectOption({ label: "Damage" });
  await counted(page, "Ghee").fill("6");
  await expect(page.getByText("+2 over")).toBeVisible();

  await expect(page.getByRole("button", { name: "Post count" })).toBeDisabled(); // unsaved changes
  await page.getByRole("button", { name: "Save sheet" }).click();
  await expect(page.getByText("Sheet saved")).toBeVisible();
  await expect(page.getByRole("button", { name: "Post count" })).toBeEnabled();

  await page.getByRole("button", { name: "Post count" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Post count" }).click();
  await expect(page.getByText("What it found")).toBeVisible();
  await expect(page.getByText("Posted").first()).toBeVisible();
  await expect(page.getByRole("button", { name: "Post count" })).toHaveCount(0); // immutable now

  await expectStock(page, milkCode, /\b7\b/);
  await expectStock(page, gheeCode, /\b6\b/);
});

test("a second post is refused by the server — a posted count cannot be posted again", async () => {
  const again = await backend.tryPost(`/api/v1/stock-counts/${countId}/post`);
  expect(again.status).toBe(409);
  expect(again.text).toContain("INVENTORY.COUNT_NOT_DRAFT");
});

test.describe("a counter who may not adjust stock", () => {
  test.use({ storageState: { cookies: [], origins: [] } });

  test("gets a blind sheet — no books figure, no difference — and cannot post it", async ({ page }) => {
    await page.goto("/login");
    await page.getByLabel("Username").fill(counterToken.name);
    await page.getByLabel("Password").fill(counterToken.password);
    await page.getByRole("button", { name: "Sign in" }).click();
    await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();

    await page.goto(url("/inventory/counts/new"));
    await page.waitForLoadState("networkidle");
    await page.getByRole("button", { name: "Open count" }).click();
    await page.waitForURL(/\/inventory\/counts\/[0-9a-f-]{36}$/);

    await expect(page.getByText(/Blind count/)).toBeVisible();
    await expect(page.getByRole("columnheader", { name: "Books say" })).toHaveCount(0);
    await expect(page.getByRole("columnheader", { name: "Difference" })).toHaveCount(0);
    await page.waitForLoadState("networkidle");
    // The sheet starts empty (listing what the books hold is book information): the counter adds what they count.
    await expect(page.getByText(/Nothing on the sheet yet/)).toBeVisible();
    await page.getByRole("combobox", { name: "Add a product" }).fill(milkCode);
    await page.getByRole("button", { name: "Add to sheet" }).click();
    await counted(page, "Milk").fill("7");
    await page.getByRole("button", { name: "Save sheet" }).click();
    await expect(page.getByText("Sheet saved")).toBeVisible();
    await expect(page.getByRole("button", { name: "Post count" })).toHaveCount(0);
  });
});
