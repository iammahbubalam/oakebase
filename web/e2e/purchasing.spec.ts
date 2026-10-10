import { expect, test } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Document forms in a fresh organization (Asia/Dhaka, UTC+6). Regression for the 2026-10-10 audit:
 * every business-time input defaulted to the UTC clock — 6 hours early.
 */
let backend: Backend;
let org: { slug: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { slug: organization.code.toLowerCase() };
  await backend.createBranch(organization.id, "HQ", "Head office");
});

test.afterAll(async () => {
  await backend?.dispose();
});

/** Minutes between the form's value (read as Dhaka wall clock) and the real Dhaka wall clock now. */
function minutesFromNowInDhaka(value: string): number {
  const dhakaNow = new Date()
    .toLocaleString("sv-SE", { timeZone: "Asia/Dhaka" })
    .replace(" ", "T")
    .slice(0, 16);
  return Math.abs(Date.parse(`${value}:00Z`) - Date.parse(`${dhakaNow}:00Z`)) / 60_000;
}

for (const path of ["/purchasing/payments/new", "/purchasing/invoices/new", "/purchasing/direct/new"]) {
  test(`${path}: the default business time is the organization's clock, not UTC`, async ({ page }) => {
    await page.goto(`/${org.slug}${path}`);
    const input = page.locator("input[type=datetime-local]");
    // The default is applied when the form hydrates, so wait for it instead of reading the server HTML.
    await expect(input).not.toHaveValue("");
    expect(minutesFromNowInDhaka(await input.inputValue())).toBeLessThan(3);
  });
}
