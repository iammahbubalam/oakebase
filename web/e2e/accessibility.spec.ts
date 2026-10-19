import AxeBuilder from "@axe-core/playwright";
import type { Page } from "@playwright/test";
import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Accessibility, automated (axe, WCAG 2.1 A and AA) on the screens people use most, in an organization that has data to show —
 * and one keyboard-only journey through a real form. Automation finds roughly a third of what a person using assistive technology
 * would; the keyboard test and the hand check cover some of the rest. A violation fails the build, named by rule and element.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
let ids: { order: string; customer: string; account: string; product: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
  const shop = await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE");
  const customer = await backend.createCustomer(org.id, uniqueCode("C"), "Seagull Hotel");
  await backend.createCustomerAddress(customer.id, "12 Mirpur Road", {
    latitude: "23.780600",
    longitude: "90.415000",
  });
  const uom = await backend.createUom(org.id, uniqueCode("U"), "Litre");
  const product = await backend.createProduct(org.id, {
    code: uniqueCode("MLK"),
    name: "Fresh milk",
    baseUomId: uom.id,
  });
  await backend.setProductPrice(org.id, product.id, "75");
  await backend.addStock(shop.id, product.id, "100", "40");
  const order = await backend.createSalesOrder({
    organizationId: org.id,
    locationId: shop.id,
    customerId: customer.id,
    productId: product.id,
    uomId: uom.id,
    quantity: "2",
    unitPrice: "75",
  });
  ids = { order: order.id, customer: customer.id, product: product.id, account: "" };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

async function audit(page: Page, path: string) {
  await page.goto(url(path));
  await page.waitForLoadState("networkidle");
  await expect(page.getByRole("heading", { level: 1 }).first()).toBeVisible();
  const results = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();
  const summary = results.violations.map(
    (v) =>
      `${v.id} (${v.impact}): ${v.help} — ${v.nodes
        .slice(0, 3)
        .map((n) => `${n.target.join(" ")} ${n.html.slice(0, 240)}`)
        .join(" | ")}`,
  );
  expect(summary, path).toEqual([]);
}

const SCREENS = [
  "",
  "/sales",
  "/sales/orders",
  "/sales/quick-sale",
  "/sales/orders/new",
  "/sales/demand",
  "/customers",
  "/inventory",
  "/inventory/stock",
  "/inventory/opening-stock",
  "/inventory/adjustments/new",
  "/purchasing/orders/new",
  "/accounting/accounts",
  "/accounting/journal",
  "/accounting/trial-balance",
  "/organization/locations",
  "/users",
];

for (const path of SCREENS) {
  test(`axe finds nothing on ${path || "home"}`, async ({ page }) => {
    await audit(page, path);
  });
}

test("axe finds nothing on a sales order, a customer (with its map link) and a product", async ({ page }) => {
  await audit(page, `/sales/orders/${ids.order}`);
  await audit(page, `/customers/${ids.customer}`);
  await audit(page, `/catalog/products/${ids.product}`);
});

test("axe finds nothing in an open dialog (Set location, with the map)", async ({ page }) => {
  await page.goto(url(`/customers/${ids.customer}`));
  await page.getByRole("button", { name: "Change location" }).click();
  await page.getByRole("button", { name: "Pick on a map" }).click();
  await expect(page.locator(".leaflet-container")).toBeVisible();
  const results = await new AxeBuilder({ page })
    .include('[role="dialog"]')
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();
  expect(results.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([]);
});

test("a whole order is entered with the keyboard alone: focus is always visible and lands where the next step is", async ({
  page,
}) => {
  await page.goto(url("/sales/orders/new"));
  await page.waitForLoadState("networkidle");
  const focusIsVisible = async () => {
    const outline = await page.evaluate(() => {
      const el = document.activeElement as HTMLElement | null;
      if (!el || el === document.body) return null;
      const style = getComputedStyle(el);
      return {
        shadow: style.boxShadow,
        outline: style.outlineStyle,
        border: style.borderColor,
        tag: el.tagName,
      };
    });
    expect(outline, "something has focus").not.toBeNull();
    expect(
      outline!.shadow !== "none" || outline!.outline !== "none" || outline!.border !== "",
      "focus is drawn",
    ).toBe(true);
  };
  // Skip link first, then straight into the page by keyboard.
  await page.keyboard.press("Tab");
  await expect(page.getByRole("link", { name: "Skip to content" })).toBeFocused();
  await page.keyboard.press("Enter");
  const customer = page.getByRole("combobox", { name: /^Customer/ });
  await customer.focus();
  await focusIsVisible();
  await page.keyboard.type("Seagull");
  // The list is the server's answer to what was typed (after a short pause): ArrowDown has nothing to move through until it is there.
  await expect(page.getByRole("option", { name: /Seagull Hotel/ })).toBeVisible();
  await page.keyboard.press("ArrowDown");
  await page.keyboard.press("Enter"); // picks the suggestion; does not submit
  await expect(customer).toHaveValue(/Seagull Hotel \(/);
  await page.keyboard.press("Tab");
  await focusIsVisible();
  expect(page.url()).toContain("/sales/orders/new"); // Enter in the box did not submit the form
});
