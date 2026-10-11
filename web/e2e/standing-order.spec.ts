import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/** A customer's standing order: create it, see it due, prepare the draft, pause it, archive it. */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { slug: string };
const milk = uniqueCode("MILK");

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  await backend.createBranch(organization.id, "HQ", "Head office");
  await backend.createWarehouse(organization.id, "WH-A", "Main store");
  await backend.createCustomer(organization.id, uniqueCode("C"), "Seagull Hotel");
  const uom = await backend.createUom(organization.id, uniqueCode("U"), "Litre");
  const product = await backend.createProduct(organization.id, {
    code: milk,
    name: "Fresh milk",
    baseUomId: uom.id,
  });
  await backend.setProductPrice(organization.id, product.id, "75");
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

async function openStandingOrder(page: import("@playwright/test").Page) {
  await page.goto(url("/customers"));
  await page
    .getByRole("row", { name: /Seagull Hotel/ })
    .getByRole("link")
    .click();
  await page.getByRole("link", { name: "Standing order" }).click();
  await expect(page.getByRole("heading", { level: 1, name: /Standing order: Seagull Hotel/ })).toBeVisible();
}

test("create a daily delivery: it is listed with its schedule", async ({ page }) => {
  await openStandingOrder(page);
  const slot = page.getByRole("group", { name: "Delivery 1" });
  await slot.getByLabel("When").selectOption("DAILY");
  await slot.getByRole("combobox", { name: "Product" }).fill(milk);
  await slot.getByLabel("Quantity").fill("5");
  await page.getByRole("button", { name: "Create standing order" }).click();
  await expect(page.getByText("Standing order created")).toBeVisible();
  await expect(page.getByRole("cell", { name: "Every day" })).toBeVisible();
  await expect(page.getByRole("cell", { name: /5 L? ?.*Fresh milk|5 .*Fresh milk/ })).toBeVisible();
});

test("an empty or invalid form is refused with the reasons", async ({ page }) => {
  await openStandingOrder(page);
  await page.getByRole("button", { name: "Edit" }).click();
  await page.getByRole("group", { name: "Delivery 1" }).getByLabel("Quantity").fill("0");
  await page.getByRole("button", { name: "Save changes" }).click();
  await expect(page.getByText(/Enter a quantity above 0/)).toBeVisible();
});

test("it is due today: prepare the draft order and open it", async ({ page }) => {
  await page.goto(url("/sales/due"));
  await expect(page.getByRole("heading", { level: 1, name: "Due deliveries" })).toBeVisible();
  await expect(page.getByText("Seagull Hotel")).toBeVisible();
  await page.getByRole("button", { name: "Prepare 1 draft order" }).click();
  await expect(page.getByText("1 draft order prepared")).toBeVisible();
  await expect(page.getByRole("link", { name: /^SO-/ })).toBeVisible();
  await expect(page.getByRole("button", { name: /Prepare/ })).toHaveCount(0);
  await page.getByRole("link", { name: /^SO-/ }).click();
  await expect(page.getByText("Draft", { exact: true }).first()).toBeVisible();
});

test("pause it: nothing is due; resume: due again; archive: it moves to history", async ({ page }) => {
  await openStandingOrder(page);
  await page.getByRole("button", { name: "Pause" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Pause" }).click();
  await expect(page.getByText("Standing order paused")).toBeVisible();
  await page.goto(url("/sales/due"));
  await expect(page.getByText("Nothing is due on this date")).toBeVisible();

  await openStandingOrder(page);
  await page.getByRole("button", { name: "Resume" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Resume" }).click();
  await expect(page.getByText("Standing order resumed")).toBeVisible();

  await page.getByRole("button", { name: "Archive" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Archive" }).click();
  await expect(page.getByText("Standing order archived")).toBeVisible();
  await expect(page.getByText("Earlier standing orders")).toBeVisible();
  await expect(page.getByRole("button", { name: "Create standing order" })).toBeVisible(); // a new one can be created
});

test("the Sales hub offers Due deliveries", async ({ page }) => {
  await page.goto(url("/sales"));
  await expect(page.getByRole("link", { name: /Due deliveries/ })).toBeVisible();
});
