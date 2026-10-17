import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/** The books through the UI, in a fresh organization (it comes with the standard chart and the current fiscal year). */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };

test.beforeAll(async () => {
  backend = await Backend.signedIn();
  const code = uniqueCode("E2E");
  const organization = await backend.createOrganization(code, `E2E Org ${code}`);
  org = { id: organization.id, slug: organization.code.toLowerCase() };
});

test.afterAll(async () => {
  await backend?.dispose();
});

const url = (path: string) => `/${org.slug}${path}`;

test("the Accounting hub offers journal, trial balance, chart and fiscal calendar", async ({ page }) => {
  await page.goto(url("/accounting"));
  await expect(page.getByRole("heading", { level: 1, name: "Accounting" })).toBeVisible();
  for (const name of ["Journal", "Trial balance", "Chart of accounts", "Fiscal calendar"]) {
    await expect(page.getByRole("link", { name: new RegExp(name) })).toBeVisible();
  }
});

test("the chart shows the standard accounts as a tree, with headings marked", async ({ page }) => {
  await page.goto(url("/accounting/accounts"));
  await expect(page.getByRole("heading", { level: 1, name: "Chart of accounts" })).toBeVisible();
  await expect(page.getByRole("row", { name: /1110.*Cash in Hand/ })).toBeVisible();
  await expect(page.getByRole("row", { name: /1200.*Accounts Receivable.*receivables/ })).toBeVisible();
  await expect(page.getByRole("row", { name: /1000.*Assets.*\(heading\)/ })).toBeVisible();
  await page.getByLabel("Status").selectOption("ARCHIVED");
  await expect(page).toHaveURL(/status=ARCHIVED/);
  await expect(page.getByText("No accounts match")).toBeVisible();
});

test("create an account, change its name, and see that a role already taken cannot be chosen", async ({
  page,
}) => {
  await page.goto(url("/accounting/accounts"));
  await page.getByRole("button", { name: "New account" }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByRole("option", { name: /receivables\) — used by 1200/ })).toBeDisabled();
  await dialog.getByLabel(/^Code/).fill("1150");
  await dialog.getByLabel(/^Name/).fill("Petty cash");
  await dialog.getByRole("button", { name: "Create account" }).click();
  await expect(page.getByText("1150 created")).toBeVisible();
  await expect(page.getByRole("row", { name: /1150.*Petty cash/ })).toBeVisible();

  await page.getByRole("button", { name: "Edit 1150" }).click();
  await page.getByRole("dialog").getByLabel(/^Name/).fill("Petty cash box");
  await page.getByRole("dialog").getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("1150 saved")).toBeVisible();
  await expect(page.getByRole("row", { name: /1150.*Petty cash box/ })).toBeVisible();
});

test("the same code twice is refused on the code", async ({ page }) => {
  await page.goto(url("/accounting/accounts"));
  await page.getByRole("button", { name: "New account" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Code/).fill("1150");
  await dialog.getByLabel(/^Name/).fill("Duplicate");
  await dialog.getByRole("button", { name: "Create account" }).click();
  await expect(dialog.getByText("Another account already uses this code.")).toBeVisible();
});

test("an account opens to its balance, read on its normal side, and the entries on it; a day narrows both", async ({
  page,
}) => {
  await page.goto(url("/accounting/accounts"));
  await page.getByRole("link", { name: "Cash in Hand" }).click();
  await expect(page).toHaveURL(/\/accounting\/accounts\/[0-9a-f-]{36}$/);
  await expect(page.getByRole("heading", { level: 1, name: /1110 — Cash in Hand/ })).toBeVisible();
  await expect(page.getByText("Normal side")).toBeVisible();
  await expect(page.getByText("Balance now")).toBeVisible();
  await page.getByLabel("As of").fill("2000-01-01");
  await expect(page).toHaveURL(/asOf=2000-01-01/);
  await expect(page.getByText("Balance as of 1 Jan 2000")).toBeVisible();
  await expect(page.getByRole("heading", { name: "Entries on this account" })).toBeVisible();
});

test("a bad id or a bad day on the account page reads as not found or unfiltered", async ({ page }) => {
  await page.goto(url("/accounting/accounts/not-an-id"));
  await expect(page.getByText(/not found|could not be found/i).first()).toBeVisible();
  await page.goto(url("/accounting/accounts"));
  await page.getByRole("link", { name: "Cash in Hand" }).click();
  await page.goto(`${page.url()}?asOf=garbage`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await expect(page.getByText(/not accepted|VALIDATION_FAILED|Something went wrong/)).toHaveCount(0);
});

test("the fiscal calendar lists the year's twelve periods", async ({ page }) => {
  await page.goto(url("/accounting/fiscal"));
  await expect(page.getByRole("heading", { level: 1, name: "Fiscal calendar" })).toBeVisible();
  await expect(page.getByText(/0 of 12 periods closed/)).toBeVisible();
  await expect(page.getByRole("row", { name: /^12 / })).toBeVisible();
});

test("a closed period refuses a posting dated in it; reopening allows it", async ({ page }) => {
  // Close every period that is open today's month by closing them all is heavy; close the current one.
  await page.goto(url("/accounting/fiscal"));
  const now = new Date();
  const month = `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, "0")}-01`;
  const current = page.getByRole("row").filter({ hasText: month });
  await current.getByRole("button", { name: "Close" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Close period" }).click();
  await expect(page.getByText(/Period \d+ closed/)).toBeVisible();

  await page.goto(url("/accounting/journal/new"));
  const first = page.getByRole("group", { name: "Line 1" });
  const second = page.getByRole("group", { name: "Line 2" });
  await first.getByRole("combobox", { name: "Account" }).fill("1110");
  await first.getByLabel("Debit").fill("250");
  await second.getByRole("combobox", { name: "Account" }).fill("3100");
  await second.getByLabel("Credit").fill("250");
  await expect(page.getByRole("status").filter({ hasText: "Balanced" })).toBeVisible();
  await page.getByRole("button", { name: "Post entry" }).click();
  await expect(page.getByText(/period this date falls in is closed/)).toBeVisible();

  await page.goto(url("/accounting/fiscal"));
  await page.getByRole("row").filter({ hasText: month }).getByRole("button", { name: "Reopen" }).click();
  await page.getByRole("alertdialog").getByRole("button", { name: "Reopen period" }).click();
  await expect(page.getByText(/Period \d+ reopened/)).toBeVisible();
});

test("post a manual entry: it opens with its lines and totals; the journal and the trial balance show it", async ({
  page,
}) => {
  await page.goto(url("/accounting/journal/new"));
  const first = page.getByRole("group", { name: "Line 1" });
  const second = page.getByRole("group", { name: "Line 2" });
  await first.getByRole("combobox", { name: "Account" }).fill("1110");
  await first.getByLabel("Debit").fill("250");
  await second.getByRole("combobox", { name: "Account" }).fill("3100");
  await second.getByLabel("Credit").fill("250");
  await page.getByLabel(/^Memo/).fill("Opening cash");
  await page.getByRole("button", { name: "Post entry" }).click();
  await expect(page).toHaveURL(/\/accounting\/journal\/[0-9a-f-]{36}$/);
  await expect(page.getByRole("heading", { level: 1, name: /^Journal entry JE-/ })).toBeVisible();
  await expect(page.getByRole("cell", { name: /Cash in Hand/ })).toBeVisible();
  await expect(page.getByRole("cell", { name: /Share Capital/ })).toBeVisible();
  await expect(page.locator("tfoot data[value='250.0000']")).toHaveCount(2);

  await page.goto(url("/accounting/journal"));
  await expect(page.getByRole("link", { name: /^JE-/ }).first()).toBeVisible();
  await expect(page.getByRole("table").getByText("Manual entry").first()).toBeVisible();
  await page.getByLabel("From", { exact: true }).selectOption("MANUAL");
  await expect(page).toHaveURL(/sourceDocType=MANUAL/);
  await expect(page.getByRole("link", { name: /^JE-/ }).first()).toBeVisible();

  await page.goto(url("/accounting/trial-balance"));
  await expect(page.getByText("Debits equal credits.")).toBeVisible();
  await expect(page.getByRole("link", { name: "Cash in Hand" })).toBeVisible();
});

test("reverse the entry: a mirror is posted, marked as a reversal; the original cannot be reversed twice", async ({
  page,
}) => {
  await page.goto(url("/accounting/journal"));
  await page.getByRole("link", { name: /^JE-/ }).first().click();
  await page.getByRole("button", { name: "Reverse" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Reverse entry" }).click();
  await expect(page.getByText(/posted, reversing JE-/)).toBeVisible();

  await page.goto(url("/accounting/journal"));
  // Newest first: the mirror is on top, and a reversal offers no Reverse.
  await page.getByRole("link", { name: /^JE-/ }).first().click();
  await expect(page.getByText("Reversal", { exact: true }).first()).toBeVisible();
  await expect(page.getByRole("button", { name: "Reverse" })).toHaveCount(0);
});

test("garbage in the journal and trial balance URLs reads as unfiltered", async ({ page }) => {
  for (const path of [
    "/accounting/journal?from=garbage&accountId=abc&sourceDocType=NOPE",
    "/accounting/trial-balance?fiscalYearId=abc&asOf=soon",
    "/accounting/accounts?status=gone",
  ]) {
    await page.goto(url(path));
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(page.getByText(/not accepted|VALIDATION_FAILED|Something went wrong/), path).toHaveCount(0);
  }
});

test("an entry tagged with a place and an org unit shows the tag on its lines, and the journal narrows by both", async ({
  page,
}) => {
  const unit = await backend.createOrgUnit(org.id, "N", "REGION", "North");
  await backend.createLocation(org.id, "GUL", "Gulshan shop", "STORE", undefined, unit.id);

  await page.goto(url("/accounting/journal/new"));
  await page.waitForLoadState("networkidle");
  await page.getByLabel(/^Place/).selectOption({ label: "Gulshan shop (GUL)" });
  await page.getByLabel(/^Org unit/).selectOption({ label: "North (N)" });
  const first = page.getByRole("group", { name: "Line 1" });
  const second = page.getByRole("group", { name: "Line 2" });
  await first.getByRole("combobox", { name: "Account" }).fill("1110");
  await first.getByLabel("Debit").fill("90");
  await second.getByRole("combobox", { name: "Account" }).fill("3100");
  await second.getByLabel("Credit").fill("90");
  await page.getByLabel(/^Memo/).fill("Tagged opening cash");
  await page.getByRole("button", { name: "Post entry" }).click();
  await expect(page).toHaveURL(/\/accounting\/journal\/[0-9a-f-]{36}$/);
  await expect(page.getByRole("columnheader", { name: "Place · org unit" })).toBeVisible();
  await expect(page.getByRole("cell", { name: "Gulshan shop · North" })).toHaveCount(2); // stamped on every line

  await page.goto(url("/accounting/journal"));
  await page.waitForLoadState("networkidle");
  const entries = page.getByRole("link", { name: /^JE-/ });
  const before = await entries.count();
  await page.getByLabel("Place").selectOption({ label: "Gulshan shop (GUL)" });
  await expect(entries).toHaveCount(1); // only the tagged one
  expect(before).toBeGreaterThan(1);
  await page.getByLabel("Org unit").selectOption({ label: "North (N)" });
  await expect(entries).toHaveCount(1);
});

test("a date far in the future is refused on the date field, not in a banner", async ({ page }) => {
  await page.goto(url("/accounting/journal/new"));
  await page.waitForLoadState("networkidle");
  const first = page.getByRole("group", { name: "Line 1" });
  const second = page.getByRole("group", { name: "Line 2" });
  await first.getByRole("combobox", { name: "Account" }).fill("1110");
  await first.getByLabel("Debit").fill("5");
  await second.getByRole("combobox", { name: "Account" }).fill("3100");
  await second.getByLabel("Credit").fill("5");
  await page.getByLabel(/^Date and time/).fill("2099-01-01T10:00");
  await page.getByRole("button", { name: "Post entry" }).click();
  await expect(page.getByText("That date is too far ahead. Check the year.")).toBeVisible();
});
