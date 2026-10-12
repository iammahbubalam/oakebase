import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * A super administrator creates and manages companies from the app (they could only edit the one they were in):
 * create, a taken code is refused on the field, open the new company, archive it, activate it again.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let home: { slug: string };
const code = uniqueCode("NEWCO");
const name = `Brand New Foods ${code}`;

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const base = uniqueCode("E2E");
  const organization = await backend.createOrganization(base, `E2E Org ${base}`);
  home = { slug: organization.code.toLowerCase() };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const row = (page: import("@playwright/test").Page) => page.getByRole("row").filter({ hasText: code });

test("the menu offers Companies; a new company is created with the defaults for Bangladesh", async ({
  page,
}) => {
  await page.goto(`/${home.slug}`);
  await page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Companies" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "Companies" })).toBeVisible();

  await page.getByRole("button", { name: "New company" }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByLabel(/^Currency/)).toHaveValue("BDT");
  await expect(dialog.getByLabel(/^Fiscal year starts/)).toHaveValue("7");
  await expect(dialog.getByLabel(/^Timezone/)).toHaveValue("Asia/Dhaka");
  await dialog.getByLabel(/^Code/).fill(code);
  await dialog.getByRole("button", { name: "Create company" }).click();
  await expect(dialog.getByText("Name is required.").or(dialog.getByText("Enter a name."))).toBeVisible();

  await dialog.getByLabel(/^Name/).fill(name);
  await dialog.getByRole("button", { name: "Create company" }).click();
  await expect(row(page)).toBeVisible();
  await expect(row(page)).toContainText(name);
  await expect(row(page)).toContainText("BDT");
  await expect(row(page)).toContainText("Active");
});

test("a code that is taken is refused on the field and the typed values stay", async ({ page }) => {
  await page.goto(`/${home.slug}/organizations`);
  await page.getByRole("button", { name: "New company" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Code/).fill(code);
  await dialog.getByLabel(/^Name/).fill("Somebody Else");
  await dialog.getByRole("button", { name: "Create company" }).click();
  await expect(dialog.getByText("Another company already uses this code.")).toBeVisible();
  await expect(dialog.getByLabel(/^Name/)).toHaveValue("Somebody Else");
});

test("open the new company: it starts empty, with its own chart of accounts", async ({ page }) => {
  await page.goto(`/${home.slug}/organizations`);
  await row(page)
    .getByRole("link", { name: `Open ${code}` })
    .click();
  await expect(page).toHaveURL(new RegExp(`/${code.toLowerCase()}/?$`));
  await page.goto(`/${code.toLowerCase()}/accounting/accounts`);
  await expect(page.getByText("Cash in Hand")).toBeVisible();
});

test("archive and activate it again", async ({ page }) => {
  await page.goto(`/${home.slug}/organizations`);
  await row(page)
    .getByRole("button", { name: /Archive/ })
    .click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: /Archive/ })
    .click();
  await expect(row(page)).toContainText("Archived");
  await expect(row(page).getByRole("link", { name: `Open ${code}` })).toHaveCount(0);
  await row(page)
    .getByRole("button", { name: /Activate/ })
    .click();
  await expect(row(page)).toContainText("Active");
});
