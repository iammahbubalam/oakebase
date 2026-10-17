import { expect, test } from "./support/test";
import { Backend, uniqueCode } from "./support/backend";

/**
 * Users and roles through the real backend, in a fresh organization: create a user (a short password and a
 * taken username are refused on the field), create a role by choosing permissions, assign it to the user,
 * revoke it, then lock the account down by deactivating it.
 */
test.describe.configure({ mode: "serial" });

let backend: Backend;
let org: { id: string; slug: string };
const username = uniqueCode("clerk").toLowerCase();
const roleCode = uniqueCode("ROLE");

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

test("create a user: a short password is refused, then it works and the user is listed", async ({ page }) => {
  await page.goto(url("/users"));
  await page.getByRole("link", { name: "New user" }).click();
  await page.getByLabel(/^Username/).fill(username);
  await page.getByLabel(/^Display name/).fill("Nadia Clerk");
  await page.getByLabel(/^Password/).fill("abc");
  await page.getByRole("button", { name: "Create user" }).click();
  await expect(page.getByText("Enter at least 8 characters.")).toBeVisible();

  await page.getByLabel(/^Password/).fill("a-long-enough-password");
  await page.getByRole("button", { name: "Create user" }).click();
  await page.waitForURL(/\/users$/);
  await expect(page.getByRole("table").getByText(username)).toBeVisible();
});

test("the users list finds a user by name or username", async ({ page }) => {
  await page.goto(url("/users"));
  const search = page.getByRole("searchbox", { name: "Search users by username or name" });
  await search.fill("Nadia");
  await expect(page.getByRole("table").getByText(username)).toBeVisible();
  await search.fill("nobody-has-this-name");
  await expect(page.getByText("No user matches that search")).toBeVisible();
});

test("a username that is taken is refused and the typed values stay", async ({ page }) => {
  await page.goto(url("/users/new"));
  await page.getByLabel(/^Username/).fill(username);
  await page.getByLabel(/^Display name/).fill("Someone Else");
  await page.getByLabel(/^Password/).fill("a-long-enough-password");
  await page.getByRole("button", { name: "Create user" }).click();
  await expect(page).toHaveURL(/\/users\/new$/);
  await expect(page.getByLabel(/^Display name/)).toHaveValue("Someone Else");
});

test("create a role: at least one permission is required", async ({ page }) => {
  await page.goto(url("/users/roles"));
  await page.getByRole("link", { name: "New role" }).click();
  await page.getByLabel(/^Role code/).fill(roleCode);
  await page.getByLabel(/^Role name/).fill("Counter clerk");
  await page.getByRole("button", { name: "Create role" }).click();
  await expect(page.getByText("Select at least one permission.")).toBeVisible();

  await page.getByText("SALES.SELL", { exact: true }).click();
  await page.getByRole("button", { name: "Create role" }).click();
  await page.waitForURL(/\/users\/roles\/[0-9a-f-]{36}$/);
  await expect(page.getByText("SALES.SELL").first()).toBeVisible();
});

test("assign the role to the user, then revoke it", async ({ page }) => {
  await page.goto(url("/users"));
  await page.getByRole("table").getByRole("link", { name: username }).click();
  await page.waitForURL(/\/users\/[0-9a-f-]{36}$/);

  await page.getByRole("button", { name: "Assign role" }).click();
  await page
    .getByRole("dialog")
    .getByLabel(/^Role/)
    .selectOption({ label: `Counter clerk (${roleCode})` });
  await page.getByRole("dialog").getByRole("button", { name: "Assign role" }).click();
  await expect(page.getByText("Counter clerk").first()).toBeVisible();

  await page.getByRole("button", { name: "Revoke role" }).click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: /Revoke/ })
    .click();
  await expect(page.getByRole("button", { name: "Revoke role" })).toHaveCount(0);
});

test("deactivate and activate the user", async ({ page }) => {
  await page.goto(url("/users"));
  await page.getByRole("table").getByRole("link", { name: username }).click();
  await page.waitForURL(/\/users\/[0-9a-f-]{36}$/);
  await page.getByRole("button", { name: /Deactivate|Archive/ }).click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: /Deactivate|Archive/ })
    .click();
  await expect(page.getByRole("button", { name: "Activate" })).toBeVisible();
  await page.getByRole("button", { name: "Activate" }).click();
  await expect(page.getByRole("button", { name: /Deactivate|Archive/ })).toBeVisible();
});
