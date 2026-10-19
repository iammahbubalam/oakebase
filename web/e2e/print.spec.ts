import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/** A document prints as a document: the application around it is gone, the company is named at the top, the buttons are not printed. */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string; name: string };
let orderNo: string;
let orderId: string;

test.beforeAll(async () => {
  test.setTimeout(240_000); // a sign-in may have to wait out the server's rate limit (see Backend.asUser)
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase(), name: organization.name };
  const shop = await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE");
  const customer = await backend.createCustomer(org.id, uniqueCode("C"), "Seagull Hotel");
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const product = await backend.createProduct(org.id, {
    code: uniqueCode("MLK"),
    name: "Fresh milk",
    baseUomId: uom.id,
  });
  // The order is recorded by a person of this organization, so the page can name them.
  const seller = await backend.createRole(org.id, uniqueCode("SEL"), "Seller", ["SALES.SELL", "SALES.READ"]);
  const sellerPassword = `Pw-${uniqueCode("x")}-9z!`;
  const sellerName = `sel${uniqueCode("u").slice(-6)}`.toLowerCase();
  const sellerUser = await backend.createUser(org.id, sellerName, "Rahim Seller", sellerPassword);
  await backend.assignRole(sellerUser.id, seller.id, "ORGANIZATION", org.id);
  const sellerClient = await Backend.asUser(sellerName, sellerPassword);
  const order = await sellerClient.createSalesOrder({
    organizationId: org.id,
    locationId: shop.id,
    customerId: customer.id,
    productId: product.id,
    uomId: uom.id,
    quantity: "2",
    unitPrice: "75",
  });
  orderId = order.id;
  orderNo = order.orderNo;
  await sellerClient.dispose();
});

test.afterAll(async () => {
  await backend?.dispose();
});

test("on screen: the application is there and a Print button is offered", async ({ page }) => {
  await page.goto(`/${org.slug}/sales/orders/${orderId}`);
  await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Print" })).toBeVisible();
});

test("on paper: no sidebar, no top bar, no buttons; the company and the document are", async ({ page }) => {
  await page.goto(`/${org.slug}/sales/orders/${orderId}`);
  await expect(page.getByRole("heading", { level: 1, name: new RegExp(orderNo) })).toBeVisible();
  await page.emulateMedia({ media: "print" });
  await expect(page.getByRole("navigation", { name: "Main" })).toBeHidden();
  await expect(page.getByRole("button", { name: "Print" })).toBeHidden();
  await expect(page.getByRole("button", { name: "Sign out" })).toBeHidden();
  await expect(page.getByText(org.name, { exact: true }).first()).toBeVisible(); // the letterhead
  await expect(page.getByRole("heading", { level: 1, name: new RegExp(orderNo) })).toBeVisible();
  await expect(page.getByText("Fresh milk")).toBeVisible();
});

test("the order says who recorded it, by name, to a person who may read users", async ({ page }) => {
  await page.goto(`/${org.slug}/sales/orders/${orderId}`);
  await expect(page.getByText(/^Recorded by Rahim Seller/)).toBeVisible();
});
