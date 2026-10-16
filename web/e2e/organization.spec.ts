import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * The Organization area (W-035 … W-037) through the real backend, in a fresh organization:
 * company details (edit → the shell shows the new name). The structure screens (locations, org units,
 * location types, inventory settings) get their own specs in G3 slice 2.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string; name: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase(), name: organization.name };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("company details: edit name and timezone; the shell shows the new name", async ({ page }) => {
  await page.goto(url("/organization"));
  await expect(page.getByRole("heading", { level: 1, name: org.name })).toBeVisible();
  await expect(page.getByText("Asia/Dhaka")).toBeVisible();

  await page.getByRole("button", { name: "Edit" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Name/).fill(`${org.name} (renamed)`);
  await dialog.getByLabel(/^Legal name/).fill("Rahman Dairy Ltd");
  await dialog.getByLabel(/^Timezone/).selectOption("Asia/Dubai");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(dialog).toHaveCount(0);

  await expect(page.getByRole("heading", { level: 1, name: `${org.name} (renamed)` })).toBeVisible();
  await expect(page.getByText("Asia/Dubai")).toBeVisible();
  await expect(page.getByText("Rahman Dairy Ltd")).toBeVisible();
  // The shell's organization switcher shows the new name too.
  await expect(page.getByLabel("Organization").locator("option:checked")).toHaveText(`${org.name} (renamed)`);
});
