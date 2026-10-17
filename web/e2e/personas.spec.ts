import { expect, test } from "./support/test";
import { Backend } from "./support/backend";
import {
  NOT_FOUND_TEXT,
  buildCompany,
  expectNoPermissionCodes,
  loginAs,
  type Company,
  type PersonaKey,
} from "./support/personas";

/**
 * Each person of the demo company (guide §5) walks the screens: what they must see and do, and — the negative case — what is not
 * theirs. A document at a place outside a person's reach reads "Not found, or not available to you." (never "forbidden", which
 * would reveal the document exists), and no page ever shows a permission code. The company is built in this file's own
 * organization through the administrator's client.
 */
test.describe.configure({ mode: "serial" });

let admin: Backend;
let co: Company;

test.beforeAll(async () => {
  admin = await Backend.signedIn();
  co = await buildCompany(admin);
});

test.afterAll(async () => {
  await admin?.dispose();
});

const url = (path: string) => `/${co.slug}${path}`;
const menu = (page: import("@playwright/test").Page) => page.getByRole("navigation", { name: "Main" });
const NO_ACCESS = /You don't have access to/;

function asPersona(key: PersonaKey, body: () => void) {
  test.describe(`persona: ${key}`, () => {
    test.use({ storageState: { cookies: [], origins: [] } });
    test.beforeEach(async ({ page }) => loginAs(page, co.personas[key]));
    body();
  });
}

test("admin: every area is in the menu, including Companies and the audit log; a random id is simply not found", async ({
  page,
}) => {
  await page.goto(url("/"));
  for (const name of [
    "Sales",
    "Purchasing",
    "Inventory",
    "Accounting",
    "Organization",
    "Companies",
    "Users & roles",
    "Audit log",
  ]) {
    await expect(menu(page).getByRole("link", { name })).toBeVisible();
  }
  await page.goto(url("/sales/orders/0194a1b2-7c3d-7e4f-8a5b-6c7d8e9f0a1b"));
  await expect(page.getByText(NOT_FOUND_TEXT)).toBeVisible();
  await page.goto(url("/organization/locations"));
  await expect(page.getByRole("button", { name: "New location" })).toBeVisible();
});

asPersona("manager", () => {
  test("sells and manages at the wholesale store, and sees only its documents", async ({ page }) => {
    await page.goto(url("/sales/orders"));
    await expect(page.getByRole("row").filter({ hasText: /SO-/ })).toHaveCount(1);
    await page.goto(url(`/sales/orders/${co.orders.whs}`));
    await expect(page.getByRole("button", { name: "Confirm order" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Cancel order" })).toBeVisible();
    await expectNoPermissionCodes(page);
  });

  test("another place's order is not found — in Gulshan, in Chattogram — never 'forbidden'", async ({
    page,
  }) => {
    for (const id of [co.orders.gul, co.orders.ctg]) {
      await page.goto(url(`/sales/orders/${id}`));
      await expect(page.getByText(NOT_FOUND_TEXT)).toBeVisible();
      await expect(page.getByText(/forbidden/i)).toHaveCount(0);
    }
  });

  test("the books are not theirs: no Accounting in the menu, and the URL says so", async ({ page }) => {
    await expect(menu(page).getByRole("link", { name: "Accounting" })).toHaveCount(0);
    await page.goto(url("/accounting"));
    await expect(page.getByText(NO_ACCESS)).toBeVisible();
    await expectNoPermissionCodes(page);
  });
});

asPersona("shop", () => {
  test("sells at Gulshan only: the place list holds Gulshan, with the back room disabled — no other shop is even named", async ({
    page,
  }) => {
    await page.goto(url("/sales/orders/new"));
    await page.waitForLoadState("networkidle");
    const place = page.getByLabel(/^Sold from/);
    await expect(place.locator("option", { hasText: "Gulshan Shop" })).toBeEnabled();
    await expect(place.locator("option", { hasText: "Gulshan back room" })).toBeDisabled();
    for (const other of ["Wholesale", "Chattogram", "Central"]) {
      await expect(place.locator("option", { hasText: other })).toHaveCount(0);
    }
    await expectNoPermissionCodes(page);
  });

  test("Chattogram's and the wholesale store's orders are not found; the chart of accounts is not available", async ({
    page,
  }) => {
    for (const id of [co.orders.ctg, co.orders.whs]) {
      await page.goto(url(`/sales/orders/${id}`));
      await expect(page.getByText(NOT_FOUND_TEXT)).toBeVisible();
    }
    await page.goto(url("/accounting/accounts"));
    await expect(page.getByText(NO_ACCESS)).toBeVisible();
  });
});

asPersona("counter", () => {
  test("takes a quick sale at Chattogram; may ask for stock but not send, move or adjust it", async ({
    page,
  }) => {
    await page.goto(url("/sales/quick-sale"));
    await page.waitForLoadState("networkidle");
    await expect(page.getByLabel(/^Sold from/).locator("option:checked")).toContainText("Chattogram Shop");

    await page.goto(url("/inventory/transfers/new"));
    await page.waitForLoadState("networkidle");
    await expect(page.getByRole("radio", { name: /^Ask for stock/ })).toBeEnabled();
    await expect(page.getByRole("radio", { name: /^Send stock out/ })).toBeDisabled();
    await expect(page.getByRole("radio", { name: /^Move it now/ })).toBeDisabled();

    await page.goto(url("/inventory/adjustments/new"));
    await expect(page.getByText(NO_ACCESS)).toBeVisible();
    await expectNoPermissionCodes(page);
  });

  test("can plan the day from the demand screen and never sees another place on it", async ({ page }) => {
    for (const offset of [0, 1]) {
      const day = new Date(Date.now() + offset * 86_400_000).toISOString().slice(0, 10);
      await page.goto(url(`/sales/demand?date=${day}`));
      await expect(page.getByRole("heading", { level: 1, name: "Next-day demand" })).toBeVisible();
      await expect(page.getByText(/Gulshan|Dhaka Wholesale|Central/)).toHaveCount(0);
      await expectNoPermissionCodes(page);
    }
  });

  test("can confirm an order but never cancel or close it; Gulshan's order is not found", async ({
    page,
  }) => {
    await page.goto(url(`/sales/orders/${co.orders.ctg}`));
    await expect(page.getByRole("button", { name: "Confirm order" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Cancel order" })).toHaveCount(0);
    await page.goto(url(`/sales/orders/${co.orders.gul}`));
    await expect(page.getByText(NOT_FOUND_TEXT)).toBeVisible();
  });
});

asPersona("store", () => {
  test("adjusts stock at the central warehouse and sells nothing", async ({ page }) => {
    await page.goto(url("/inventory/adjustments/new"));
    await page.waitForLoadState("networkidle");
    await expect(page.getByLabel(/^Place/).locator("option", { hasText: "Central Warehouse" })).toBeEnabled();
    await expect(page.getByLabel(/^Place/).locator("option", { hasText: "Gulshan" })).toHaveCount(0);
    await page.goto(url("/sales/orders/new"));
    await expect(page.getByText(NO_ACCESS)).toBeVisible();
    await expect(menu(page).getByRole("link", { name: "Accounting" })).toHaveCount(0);
    await expectNoPermissionCodes(page);
  });

  test("a sales order, by its id, is not theirs to read", async ({ page }) => {
    await page.goto(url(`/sales/orders/${co.orders.whs}`));
    await expect(page.getByText(new RegExp(`${NO_ACCESS.source}|Not found`))).toBeVisible();
  });
});

asPersona("region", () => {
  test("reads every Dhaka place — Gulshan Shop through two nested units, and its back room — and not Chattogram", async ({
    page,
  }) => {
    await page.goto(url("/inventory/stock"));
    await page.waitForLoadState("networkidle");
    const place = page.getByLabel("Place:");
    for (const name of [
      "Dhaka Wholesale",
      "Central Warehouse",
      "Central DC",
      "Gulshan Shop",
      "Gulshan back room",
    ]) {
      await expect(place.locator("option", { hasText: name })).toHaveCount(1);
    }
    await expect(place.locator("option", { hasText: "Chattogram" })).toHaveCount(0);
  });

  test("reads Gulshan's order, not Chattogram's, and can sell or adjust nowhere", async ({ page }) => {
    await page.goto(url(`/sales/orders/${co.orders.gul}`));
    await expect(page.getByText(/Order SO-|SO-/).first()).toBeVisible();
    await expect(page.getByRole("button", { name: "Confirm order" })).toHaveCount(0);
    await page.goto(url(`/sales/orders/${co.orders.ctg}`));
    await expect(page.getByText(NOT_FOUND_TEXT)).toBeVisible();
    await page.goto(url("/sales/orders/new"));
    await expect(page.getByText(NO_ACCESS)).toBeVisible();
    await page.goto(url("/inventory/adjustments/new"));
    await expect(page.getByText(NO_ACCESS)).toBeVisible();
    await expectNoPermissionCodes(page);
  });
});

asPersona("dc", () => {
  test("sells at the distribution centre because its selling is on; switched off, the page says where to fix it — a capability, not a permission", async ({
    page,
  }) => {
    await page.goto(url("/sales/orders/new"));
    await page.waitForLoadState("networkidle");
    await expect(page.getByLabel(/^Sold from/).locator("option", { hasText: "Central DC" })).toBeEnabled();

    await admin.setCapabilities(co.places.dc.id, ["HOLD_STOCK", "RECEIVE"]);
    try {
      await page.goto(url("/sales/orders/new"));
      await expect(page.getByText("No place is set up to sell yet.")).toBeVisible();
      await expect(page.getByText(/Switch selling on for a place under Organization/)).toBeVisible();
      await expectNoPermissionCodes(page);
    } finally {
      await admin.setCapabilities(co.places.dc.id, ["HOLD_STOCK", "RECEIVE", "SELL"]);
    }
  });
});

asPersona("accounts", () => {
  test("runs the books — journal, trial balance, fiscal calendar — and nothing else", async ({ page }) => {
    for (const path of ["/accounting/journal", "/accounting/trial-balance", "/accounting/fiscal"]) {
      await page.goto(url(path));
      await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
      await expect(page.getByText(NO_ACCESS)).toHaveCount(0);
    }
    await expect(menu(page).getByRole("link", { name: "Users & roles" })).toHaveCount(0);
    for (const path of ["/inventory/adjustments/new", "/users"]) {
      await page.goto(url(path));
      await expect(page.getByText(NO_ACCESS)).toBeVisible();
    }
    await expectNoPermissionCodes(page);
  });
});
