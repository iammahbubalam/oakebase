import { expect, test } from "@playwright/test";
import { Backend, uniqueCode } from "./support/backend";
import { minutesFromNowInDhaka } from "./support/time";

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

// The invoice and payment forms open from a receipt / an invoice, so their default time is asserted in
// purchasing-flow.spec.ts.
for (const path of ["/purchasing/direct/new"]) {
  test(`${path}: the default business time is the organization's clock, not UTC`, async ({ page }) => {
    await page.goto(`/${org.slug}${path}`);
    const input = page.locator("input[type=datetime-local]");
    // The default is applied when the form hydrates, so wait for it instead of reading the server HTML.
    await expect(input).not.toHaveValue("");
    expect(minutesFromNowInDhaka(await input.inputValue())).toBeLessThan(3);
  });
}
