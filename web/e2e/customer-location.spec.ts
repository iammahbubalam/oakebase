import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";
import { loginAs, type Persona } from "./support/personas";

/**
 * A customer's place on the map (B-010), through the real backend: set by typing, by pasting, by the phone's own location and by
 * clicking a map; shown to the delivery man as "Open in Maps" on the order; changed and removed; and kept to the people the
 * server lets see it. The map's tiles are not fetched from the test (no internet is assumed): the map itself is.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
let customerId: string;
let orderId: string;
const customerName = "Seagull Hotel";
const delivery: Persona = { key: "dc", username: "", password: `Pw-${uniqueCode("x")}-9z!`, userId: "" };
const cashier: Persona = { key: "counter", username: "", password: `Pw-${uniqueCode("x")}-9z!`, userId: "" };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const shop = await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE");
  customerId = (await backend.createCustomer(org.id, uniqueCode("C"), customerName)).id;
  await backend.createCustomerAddress(customerId, "12 Mirpur Road");
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const product = await backend.createProduct(org.id, {
    code: uniqueCode("MLK"),
    name: "Fresh milk",
    baseUomId: uom.id,
  });
  orderId = (
    await backend.createSalesOrder({
      organizationId: org.id,
      locationId: shop.id,
      customerId,
      productId: product.id,
      uomId: uom.id,
      quantity: "2",
      unitPrice: "75",
    })
  ).id;
  // A delivery man: reads customers and sales, may set a place on the map, may not edit customers.
  const deliveryRole = await backend.createRole(org.id, uniqueCode("DLV"), "Delivery man", [
    "CUSTOMER.READ",
    "CUSTOMER.LOCATE",
    "SALES.READ",
  ]);
  delivery.username = `dlv${uniqueCode("u").slice(-6)}`.toLowerCase();
  delivery.userId = (
    await backend.createUser(org.id, delivery.username, "Delivery Man", delivery.password)
  ).id;
  await backend.assignRole(delivery.userId, deliveryRole.id, "ORGANIZATION", org.id);
  // A cashier: reads sales only — a pin is address data, so the order shows none to them.
  const cashierRole = await backend.createRole(org.id, uniqueCode("CSH"), "Cashier", ["SALES.READ"]);
  cashier.username = `csh${uniqueCode("u").slice(-6)}`.toLowerCase();
  cashier.userId = (await backend.createUser(org.id, cashier.username, "Cashier", cashier.password)).id;
  await backend.assignRole(cashier.userId, cashierRole.id, "ORGANIZATION", org.id);
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;
const mapsLink = (page: import("@playwright/test").Page) => page.getByRole("link", { name: "Open in Maps" });

test("an address has no place yet; pasting coordinates and saving gives it one, with Open in Maps", async ({
  page,
}) => {
  await page.goto(url(`/customers/${customerId}`));
  await expect(mapsLink(page)).toHaveCount(0);
  await page.getByRole("button", { name: "Set location" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/Paste coordinates or a map link/).fill("23.7806, 90.4150");
  await expect(dialog.getByLabel("Latitude")).toHaveValue("23.780600");
  await expect(dialog.getByLabel("Longitude")).toHaveValue("90.415000");
  await dialog.getByRole("button", { name: "Save location" }).click();
  await expect(page.getByText("Location saved")).toBeVisible();
  await expect(mapsLink(page)).toHaveAttribute("href", /query=23\.780600%2C90\.415000/);
  await expect(page.getByText(/Location typed/)).toBeVisible();
});

test("the order carries the place: the delivery man taps Open in Maps", async ({ page }) => {
  await page.goto(url(`/sales/orders/${orderId}`));
  await expect(page.getByText("Delivery location")).toBeVisible();
  await expect(mapsLink(page)).toHaveAttribute(
    "href",
    "https://www.google.com/maps/search/?api=1&query=23.780600%2C90.415000",
  );
});

test("an impossible place is said at the field and nothing is saved", async ({ page }) => {
  await page.goto(url(`/customers/${customerId}`));
  await page.getByRole("button", { name: "Change location" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Latitude").fill("123");
  await expect(dialog.getByText("Latitude is a number between -90 and 90.")).toBeVisible();
  await dialog.getByRole("button", { name: "Save location" }).click();
  await expect(dialog.getByText("Latitude is a number between -90 and 90.")).toBeVisible();
  await expect(dialog).toBeVisible(); // still open: nothing was sent
});

test.describe("the phone's own location", () => {
  test.use({
    permissions: ["geolocation"],
    geolocation: { latitude: 23.8103, longitude: 90.4125, accuracy: 12 },
  });

  test("fills the place, says how close it is, and is saved as taken from a phone", async ({ page }) => {
    await page.goto(url(`/customers/${customerId}`));
    await page.getByRole("button", { name: "Change location" }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByRole("button", { name: "Use my current location" }).click();
    await expect(
      dialog.getByText(/Found the device within about 12 m\. Check it, then save\./),
    ).toBeVisible();
    await expect(dialog.getByLabel("Latitude")).toHaveValue("23.810300");
    await dialog.getByRole("button", { name: "Save location" }).click();
    await expect(page.getByText("Location saved")).toBeVisible();
    await expect(page.getByText(/Location taken from a phone, within about 12 m/)).toBeVisible();
  });
});

test("a click on the map picks the place (the map loads only when asked for)", async ({ page }) => {
  await page.goto(url(`/customers/${customerId}`));
  await page.getByRole("button", { name: "Change location" }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.locator(".leaflet-container")).toHaveCount(0); // not loaded yet
  await dialog.getByRole("button", { name: "Pick on a map" }).click();
  const map = dialog.getByRole("application", { name: /Map: click to choose the place/ });
  await expect(map).toBeVisible();
  await expect(dialog.locator(".leaflet-container")).toBeVisible();
  await expect(dialog.getByText(/OpenStreetMap contributors/)).toBeVisible(); // the credit its terms ask for
  const before = await dialog.getByLabel("Latitude").inputValue();
  const box = (await map.boundingBox())!;
  await map.click({ position: { x: box.width / 4, y: box.height / 4 } });
  await expect(dialog.getByLabel("Latitude")).not.toHaveValue(before);
  await dialog.getByRole("button", { name: "Save location" }).click();
  await expect(page.getByText("Location saved")).toBeVisible();
  await expect(page.getByText(/Location picked on the map/)).toBeVisible();
});

test("removing the place asks first, then the address has none", async ({ page }) => {
  await page.goto(url(`/customers/${customerId}`));
  await page.getByRole("button", { name: "Change location" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Remove location" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Remove location" }).click();
  await expect(page.getByText("Location removed")).toBeVisible();
  await expect(mapsLink(page)).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Set location" })).toBeVisible();
});

test("a new address can be added with only a place — a customer found in the field", async ({ page }) => {
  await page.goto(url(`/customers/${customerId}`));
  await page.getByRole("button", { name: "Add address" }).click();
  const dialog = page.getByRole("dialog");
  await dialog
    .getByLabel(/Paste coordinates or a map link/)
    .fill("https://www.google.com/maps/@23.75,90.39,17z");
  await dialog.getByRole("button", { name: "Add address" }).click();
  await expect(page.getByText("Address added")).toBeVisible();
  await expect(page.getByText(/Location read from a map link/)).toBeVisible();
});

test.describe("who sees and may change the place", () => {
  test.use({ storageState: { cookies: [], origins: [] } });

  test("a delivery man can set a place but not edit or delete the address; the order shows him the map", async ({
    page,
  }) => {
    await loginAs(page, delivery);
    await page.goto(url(`/customers/${customerId}`));
    await expect(page.getByRole("button", { name: /Change location|Set location/ }).first()).toBeVisible();
    await expect(page.getByRole("button", { name: "Edit address" })).toHaveCount(0);
    await expect(page.getByRole("button", { name: "Delete address" })).toHaveCount(0);
    await page.goto(url(`/sales/orders/${orderId}`));
    await expect(mapsLink(page)).toBeVisible();
  });

  test("a cashier who may read sales but not customers is shown no map link on the order", async ({
    page,
  }) => {
    await loginAs(page, cashier);
    await page.goto(url(`/sales/orders/${orderId}`));
    await expect(page.getByText("Delivery location")).toHaveCount(0);
    await expect(mapsLink(page)).toHaveCount(0);
  });
});
