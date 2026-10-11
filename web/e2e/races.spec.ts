import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/** Two organizations in one session never show each other's rows, in two tabs or after switching (W-081). */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let a: { slug: string; name: string };
let b: { slug: string; name: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const make = async (customerName: string) => {
    const code = uniqueCode("E2E");
    const organization = await backend.createOrganization(code, `E2E Org ${code}`);
    await backend.createCustomer(organization.id, uniqueCode("C"), customerName);
    return { slug: organization.code.toLowerCase(), name: `E2E Org ${code}` };
  };
  a = await make("Alpha Traders");
  b = await make("Bravo Stores");
});

test.afterAll(async () => {
  await backend?.dispose();
});

test("two tabs on two organizations stay isolated", async ({ context }) => {
  const tabA = await context.newPage();
  const tabB = await context.newPage();
  await Promise.all([tabA.goto(`/${a.slug}/customers`), tabB.goto(`/${b.slug}/customers`)]);
  await expect(tabA.getByRole("cell", { name: "Alpha Traders" })).toBeVisible();
  await expect(tabB.getByRole("cell", { name: "Bravo Stores" })).toBeVisible();
  await expect(tabA.getByText("Bravo Stores")).toHaveCount(0);
  await expect(tabB.getByText("Alpha Traders")).toHaveCount(0);
  // Reloading one does not disturb the other.
  await tabA.reload();
  await expect(tabA.getByRole("cell", { name: "Alpha Traders" })).toBeVisible();
  await expect(tabB.getByRole("cell", { name: "Bravo Stores" })).toBeVisible();
});

test("switching organization shows only the new organization's rows, never the old ones, even with a slow answer", async ({
  page,
}) => {
  await page.goto(`/${a.slug}/customers`);
  await expect(page.getByRole("cell", { name: "Alpha Traders" })).toBeVisible();

  // The new organization's page answers slowly; the old rows must not linger or come back.
  await page.route(`**/${b.slug}/customers**`, async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 1500));
    await route.continue();
  });
  await page.getByRole("combobox").first().selectOption({ label: b.name });
  await expect(page).toHaveURL(new RegExp(`/${b.slug}`));
  await page.goto(`/${b.slug}/customers`);
  await expect(page.getByRole("cell", { name: "Bravo Stores" })).toBeVisible();
  await expect(page.getByText("Alpha Traders")).toHaveCount(0);

  // Back to the first: its own rows, none of the second's.
  await page.unroute(`**/${b.slug}/customers**`);
  await page.goto(`/${a.slug}/customers`);
  await expect(page.getByRole("cell", { name: "Alpha Traders" })).toBeVisible();
  await expect(page.getByText("Bravo Stores")).toHaveCount(0);
});

test("pressing a save button twice at once makes one record", async ({ page }) => {
  await page.goto(`/${a.slug}/customers/new`);
  await page.getByLabel(/^Code/).fill(uniqueCode("DBL"));
  await page.getByLabel(/^Name/).fill("Double Press Ltd");
  const save = page.getByRole("button", { name: /^Create/ });
  await save.dblclick(); // two clicks in the same instant
  await expect(page).toHaveURL(/\/customers\/[0-9a-f-]{36}$/);
  await page.goto(`/${a.slug}/customers`);
  await expect(page.getByRole("cell", { name: "Double Press Ltd" })).toHaveCount(1);
});
